package com.histmersion
package domain.library.notes

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.sources.{Import, SourceService}
import domain.media.assets.{Asset, AssetService, NewFigure}
import util.database.SharedTransactor

trait NoteImportService:
  def publish(note: NoteImportService.Prepared, creator: Creator)(using
      Granted.LibraryWrite,
      Granted.MediaWrite
  ): Either[Problems, Import.Done]

object NoteImportService:
  final case class Prepared(source: Import, figures: Vector[NewFigure])

  def apply(transactions: SharedTransactor, sources: SourceService, assets: AssetService): NoteImportService =
    Implementation(transactions, sources, assets)

  final class InMemory(transactions: SharedTransactor, sources: SourceService, assets: AssetService)
      extends NoteImportService:
    private val service = Implementation(transactions, sources, assets)
    def publish(note: Prepared, creator: Creator)(using
        Granted.LibraryWrite,
        Granted.MediaWrite
    ): Either[Problems, Import.Done] = service.publish(note, creator)

  final private class Implementation(transactions: SharedTransactor, sources: SourceService, assets: AssetService)
      extends NoteImportService:
    def publish(note: Prepared, creator: Creator)(using
        Granted.LibraryWrite,
        Granted.MediaWrite
    ): Either[Problems, Import.Done] = transactions.atomically {
      sources.imported(note.source, creator).flatMap {
        case skipped @ Import.Done.Skipped(_)      => Right(skipped)
        case written @ Import.Done.Written(source) =>
          if note.figures.isEmpty then Right(written)
          else
            for
              _ <- assets.addFigures(Asset.Source.lift.carried(source.citekey), note.figures, creator)
              current <- sources.get(source.citekey)
            yield Import.Done.Written(current)
      }
    }
