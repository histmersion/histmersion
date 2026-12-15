package com.histmersion
package domain.media.covers

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.{Asset, AssetService}

import scala.caps.SharedCapability

trait SourcePictures:
  def cover(
      source: Asset.Source,
      isbns: Vector[CoverChoice.Isbn],
      oclc: Option[CoverChoice.Oclc],
      mode: OpenLibraryService.Mode,
      creator: Creator,
      local: SourcePictures.Local^,
      files: CoverService.Files^,
      fetch: OpenLibrary.Fetch^
  )(using Granted.MediaWrite): Either[Problems, SourcePictures.Result]

object SourcePictures:
  enum Problem extends KernelProblem derives CanEqual:
    case Changed(source: Asset.Source)
    def outcome: Outcome = Outcome.Conflict

  enum Result:
    case Preview(pick: CoverChoice.Pick)
    case Stored(asset: Asset)
    case Skipped(reason: OpenLibrary.Reason)
    case Failed(problems: Problems)

  trait Local extends SharedCapability:
    def acquire(
        source: Asset.Source,
        mode: OpenLibraryService.Mode,
        creator: Creator,
        files: CoverService.Files^
    )(using Granted.MediaWrite): Either[Problems, Local.Result]

  object Local:
    enum Result:
      case Missing(isbns: Vector[CoverChoice.Isbn], oclc: Option[CoverChoice.Oclc], check: OpenLibraryService.Check)
      case Preview(key: Asset.Key)
      case Stored(asset: Asset)

  def apply(assets: AssetService, remote: OpenLibraryService): SourcePictures = Implementation(assets, remote)

  final class InMemory(assets: AssetService, remote: OpenLibraryService) extends SourcePictures:
    private val service = Implementation(assets, remote)
    def cover(
        source: Asset.Source,
        isbns: Vector[CoverChoice.Isbn],
        oclc: Option[CoverChoice.Oclc],
        mode: OpenLibraryService.Mode,
        creator: Creator,
        local: Local^,
        files: CoverService.Files^,
        fetch: OpenLibrary.Fetch^
    )(using Granted.MediaWrite): Either[Problems, Result] =
      service.cover(source, isbns, oclc, mode, creator, local, files, fetch)

  final private class Implementation(assets: AssetService, remote: OpenLibraryService) extends SourcePictures:
    def cover(
        source: Asset.Source,
        isbns: Vector[CoverChoice.Isbn],
        oclc: Option[CoverChoice.Oclc],
        mode: OpenLibraryService.Mode,
        creator: Creator,
        local: Local^,
        files: CoverService.Files^,
        fetch: OpenLibrary.Fetch^
    )(using Granted.MediaWrite): Either[Problems, Result] =
      for
        current <- assets.admitted(source)
        acquired <- local.acquire(current, mode, creator, files)
        result <- acquired match
          case Local.Result.Preview(key) =>
            Right(Result.Preview(CoverChoice.Pick.Calibre(CoverChoice.Local.lift.carried(key))))
          case Local.Result.Stored(asset)                         => Right(Result.Stored(asset))
          case Local.Result.Missing(localIsbns, localOclc, check) =>
            remote
              .acquireChecked(
                current,
                localIsbns ++ isbns,
                localOclc.flatMap(CoverChoice.Oclc.normalised).orElse(oclc),
                mode,
                creator,
                fetch,
                check
              )
              .map {
                case OpenLibraryService.Result.Preview(key)     => Result.Preview(CoverChoice.Pick.OpenLibrary(key))
                case OpenLibraryService.Result.Stored(asset)    => Result.Stored(asset)
                case OpenLibraryService.Result.Skipped(reason)  => Result.Skipped(reason)
                case OpenLibraryService.Result.Failed(problems) => Result.Failed(problems)
              }
      yield result
