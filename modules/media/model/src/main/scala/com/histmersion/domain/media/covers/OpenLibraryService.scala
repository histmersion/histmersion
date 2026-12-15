package com.histmersion
package domain.media.covers

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.assets.{
  Asset,
  AssetService,
  DisplayedPicture,
  DisplayService,
  MediaRole,
  PictureService,
  PictureTarget
}
import domain.media.imports.{ImportCheck, ImportService}
import util.database.SharedTransactor

trait OpenLibraryService:
  def acquire(
      source: Asset.Source,
      isbns: Vector[CoverChoice.Isbn],
      oclc: Option[CoverChoice.Oclc],
      mode: OpenLibraryService.Mode,
      creator: Creator,
      fetch: OpenLibrary.Fetch^
  )(using Granted.MediaWrite): Either[Problems, OpenLibraryService.Result] =
    acquireChecked(source, isbns, oclc, mode, creator, fetch, OpenLibraryService.Check.none)

  def acquireChecked(
      source: Asset.Source,
      isbns: Vector[CoverChoice.Isbn],
      oclc: Option[CoverChoice.Oclc],
      mode: OpenLibraryService.Mode,
      creator: Creator,
      fetch: OpenLibrary.Fetch^,
      check: OpenLibraryService.Check
  )(using Granted.MediaWrite): Either[Problems, OpenLibraryService.Result]

object OpenLibraryService:
  trait Check:
    def current(source: Asset.Source): Either[Problems, Unit]

  object Check:
    def none: Check = new Check:
      def current(source: Asset.Source): Either[Problems, Unit] = Right(())

  enum Mode derives CanEqual:
    case Preview, Apply

  enum Result:
    case Preview(key: CoverChoice.Key)
    case Stored(asset: Asset)
    case Skipped(reason: OpenLibrary.Reason)
    case Failed(problems: Problems)

  def apply(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService
  ): OpenLibraryService = Implementation(transactions, assets, pictures, displays, imports)

  final class InMemory(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService
  ) extends OpenLibraryService:
    private val service = Implementation(transactions, assets, pictures, displays, imports)
    def acquireChecked(
        source: Asset.Source,
        isbns: Vector[CoverChoice.Isbn],
        oclc: Option[CoverChoice.Oclc],
        mode: Mode,
        creator: Creator,
        fetch: OpenLibrary.Fetch^,
        check: Check
    )(using Granted.MediaWrite): Either[Problems, Result] =
      service.acquireChecked(source, isbns, oclc, mode, creator, fetch, check)

  final private class Implementation(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService
  ) extends OpenLibraryService:
    def acquireChecked(
        source: Asset.Source,
        isbns: Vector[CoverChoice.Isbn],
        oclc: Option[CoverChoice.Oclc],
        mode: Mode,
        creator: Creator,
        fetch: OpenLibrary.Fetch^,
        check: Check
    )(using Granted.MediaWrite): Either[Problems, Result] =
      CoverChoice.choose(None, isbns, oclc) match
        case None | Some(CoverChoice.Pick.Calibre(_)) => Right(Result.Skipped(OpenLibrary.Reason.NoKey))
        case Some(CoverChoice.Pick.OpenLibrary(key))  =>
          assets.admitted(source).flatMap { current =>
            if mode == Mode.Preview then Right(Result.Preview(key))
            else
              pictures.known(Asset.Provider("open-library"), Vector(OpenLibrary.Key.stored(key))).flatMap { known =>
                val downloaded = fetch.picture(key)
                transactions.atomically {
                  for
                    current <- assets.locked(current)
                    _ <- check.current(current)
                    result <- downloaded match
                      case Left(problems)                               => Right(Result.Failed(problems))
                      case Right(OpenLibrary.Download.Skipped(reason))  => Right(Result.Skipped(reason))
                      case Right(OpenLibrary.Download.Picture(picture)) =>
                        for
                          stored <- pictures.save(
                            picture,
                            PictureTarget.Source(current),
                            known.get(picture.key).map(_.revision),
                            creator
                          )
                          _ <- displays.setSourcePicture(
                            current,
                            stored.asset.uid,
                            MediaRole.Cover,
                            Some(DisplayedPicture.Property.lift.carried(OpenLibrary.Key.property(key))),
                            creator
                          )
                        yield Result.Stored(stored.asset)
                    _ <- imports.checked(
                      Asset.Provider("open-library"),
                      PictureTarget.Source(current),
                      result match
                        case Result.Stored(_)                                         => ImportCheck.Count(1)
                        case Result.Preview(_) | Result.Skipped(_) | Result.Failed(_) => ImportCheck.Count(0),
                      None,
                      creator
                    )
                  yield result
                }
              }
          }
