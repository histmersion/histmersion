package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Source, SourceService}
import domain.media.assets.{Asset, Bytes, NewFigure, ProviderAsset}
import domain.media.covers.{CoverCandidates, CoverChoice, CoverService, OpenLibraryService, SourcePictures}
import plugin.api.{Registry, SourceCollection}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector
import util.plugins.PluginSet
import util.plugins.guard.Guarded

final class CalibreCover(
    generation: PluginSet,
    guarded: Guarded,
    sources: SourceService,
    covers: CoverService,
    transactions: SharedTransactor
) extends SourcePictures.Local:
  def store(source: Asset.Source, creator: Creator, files: CoverService.Files^)(using
      Granted.MediaWrite
  ): Either[Problems, Option[Asset]] =
    read(source, OpenLibraryService.Mode.Apply, creator, files, CalibreCover.Metadata.Ignore).map {
      case SourcePictures.Local.Result.Stored(asset) => Some(asset)
      case SourcePictures.Local.Result.Missing(_, _, _) | SourcePictures.Local.Result.Unavailable(_, _) |
          SourcePictures.Local.Result.Preview(_) =>
        None
    }

  def acquire(
      source: Asset.Source,
      mode: OpenLibraryService.Mode,
      creator: Creator,
      files: CoverService.Files^
  )(using Granted.MediaWrite): Either[Problems, SourcePictures.Local.Result] =
    read(source, mode, creator, files, CalibreCover.Metadata.Include)

  private def read(
      source: Asset.Source,
      mode: OpenLibraryService.Mode,
      creator: Creator,
      files: CoverService.Files^,
      metadata: CalibreCover.Metadata
  )(using Granted.MediaWrite): Either[Problems, SourcePictures.Local.Result] =
    for
      key <- Citekey.lift.parsed(source).left.map(_ => NonEmptyVector.one(Asset.Problem.InvalidSource(source)))
      before <- sources.get(key)
      check = CalibreCover.Link(sources, before.calibre)
      stored <- (
        before.calibre.map(CoverCandidates.Calibre.lift.carried(_)).flatMap(CoverCandidates.Calibre.numeric),
        generation.collections.find(_.id == Registry.Id("calibre"))
      ) match
        case (Some(id), Some(contribution)) =>
          val call = guarded.collection(contribution)
          for
            _ <- call.reach
            copy <- call.cover(SourceCollection.Id.lift.carried(id))
            stored <- copy match
              case None if metadata == CalibreCover.Metadata.Include =>
                call.item(SourceCollection.Id.lift.carried(id)).map { item =>
                  val identifiers = item.map(_.metadata.identifiers).getOrElse(Map.empty)
                  val isbns =
                    identifiers.get(SourceCollection.Name("isbn")).toVector.map(CoverChoice.Isbn.lift.carried(_))
                  val oclc = identifiers.get(SourceCollection.Name("oclc")).map(CoverChoice.Oclc.lift.carried(_))
                  if item.isEmpty then
                    SourcePictures.Local.Result.Unavailable(SourcePictures.Local.Reason.MissingBook, check)
                  else if CoverChoice.choose(None, isbns, oclc).isEmpty then
                    SourcePictures.Local.Result.Unavailable(SourcePictures.Local.Reason.MissingCover, check)
                  else SourcePictures.Local.Result.Missing(isbns, oclc, check)
                }
              case None => Right(SourcePictures.Local.Result.Missing(Vector.empty, None, check))
              case Some(_) if mode == OpenLibraryService.Mode.Preview =>
                Right(SourcePictures.Local.Result.Preview(Asset.Key.lift.carried(id)))
              case Some(copy) =>
                val calibre = Asset.Key.lift.carried(id)
                val bytes = Bytes.from(copy.bytes.plain.toVector)
                for
                  prepared <- files.prepare(calibre, bytes)
                  thumbnail = files.thumbnail(calibre, prepared.figure)
                  cached = CalibreCover.Prepared(prepared, thumbnail)
                  stored <- transactions.atomically {
                    for
                      stored <- covers.upload(
                        Asset.Source.lift.carried(before.citekey),
                        Asset.Provider("calibre"),
                        calibre,
                        bytes,
                        creator,
                        cached
                      )
                      current <- sources.get(before.citekey)
                      _ <- Either.cond(
                        current.calibre == before.calibre,
                        (),
                        NonEmptyVector.one(Asset.Problem.Conflict(stored.uid))
                      )
                    yield SourcePictures.Local.Result.Stored(stored)
                  }
                yield stored
          yield stored
        case (None, _) | (_, None) => Right(SourcePictures.Local.Result.Missing(Vector.empty, None, check))
    yield stored

object CalibreCover:
  final private class Link(sources: SourceService, expected: Option[Source.CalibreId]) extends OpenLibraryService.Check:
    def current(source: Asset.Source): Either[Problems, Unit] =
      for
        key <- Citekey.lift.parsed(source).left.map(_ => NonEmptyVector.one(Asset.Problem.InvalidSource(source)))
        current <- sources.get(key)
        _ <- Either.cond(current.calibre == expected, (), NonEmptyVector.one(SourcePictures.Problem.Changed(source)))
      yield ()

  private enum Metadata derives CanEqual:
    case Include, Ignore

  final private class Prepared(picture: ProviderAsset, thumb: Option[NewFigure]) extends CoverService.Files:
    def prepare(key: Asset.Key, bytes: Bytes): Either[Problems, ProviderAsset] = Right(picture)
    def thumbnail(key: Asset.Key, figure: NewFigure): Option[NewFigure] = thumb
