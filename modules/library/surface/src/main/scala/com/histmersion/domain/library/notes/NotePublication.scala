package com.histmersion
package domain.library.notes

import api.library.sources.Import as WireImport
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.sources.Import
import domain.media.assets.{Bytes, Name, NewFigure}
import kernel.boundary.json.Base64
import util.nonempty.NonEmptyVector

trait NotePublication:
  def publish(source: Import, figures: Vector[WireImport.Figure], creator: Creator)(using
      Granted.LibraryWrite,
      Granted.MediaWrite
  ): Either[Problems, Import.Done]

object NotePublication:
  def apply(notes: NoteImportService, measure: NewFigure.Measure, largest: Bytes.Limit): NotePublication =
    Implementation(notes, measure, largest)

  final private class Implementation(notes: NoteImportService, measure: NewFigure.Measure, largest: Bytes.Limit)
      extends NotePublication:
    def publish(source: Import, figures: Vector[WireImport.Figure], creator: Creator)(using
        Granted.LibraryWrite,
        Granted.MediaWrite
    ): Either[Problems, Import.Done] =
      for
        files <- figures.foldLeft[Either[Problems, Vector[NewFigure.File]]](Right(Vector.empty)) { (before, figure) =>
          for
            previous <- before
            bytes <- Base64
              .decoded(Base64.lift.carried(figure.base64))
              .left
              .map(reason => NonEmptyVector.one(Problem.InvalidBase64(figure.name, reason)))
            value = Bytes.from(bytes.toVector)
          yield previous :+ measure.file(Name.lift.carried(figure.name), value)
        }
        prepared = NewFigure.select(files, largest)
        _ <- Either.cond(prepared.size == files.size, (), NonEmptyVector.one(Problem.Unusable))
        done <- notes.publish(NoteImportService.Prepared(source, prepared), creator)
      yield done

  enum Problem extends KernelProblem derives CanEqual:
    case InvalidBase64(name: WireImport.Figure.Name, reason: Base64.Failure)
    case Unusable
    def outcome: Outcome = Outcome.Usage
