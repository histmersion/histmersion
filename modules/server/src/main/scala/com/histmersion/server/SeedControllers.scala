package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import api.library.Citekey as WireCitekey
import api.library.notes.Seed
import api.library.sources.Source as WireSource
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.notes.{NoteFiles, NoteImportService, SourceNote}
import domain.library.sources.{Import, SourceService}
import domain.media.assets.{Bytes, NewFigure}
import kernel.Newtype
import operations.registry.Answers
import util.nonempty.NonEmptyVector
import util.storage.{Files, Key, Location, Root, StorageProblem}

import io.github.iltotore.iron.constraint.any.Pure

final class SeedControllers(
    corpus: Option[Root],
    format: SourceNote.Format,
    measure: NewFigure.Measure,
    largest: Bytes.Limit,
    notes: NoteImportService,
    sources: SourceService,
    answers: Answers
):
  import SeedControllers.*

  def seed(asked: Seed)(using Granted.LibraryWrite, Granted.MediaWrite): Either[Problems, WireSource.Imported] =
    val overwrite =
      if asked.force.contains(Seed.Force(literal = true)) then NoteFiles.Overwrite.Replace
      else NoteFiles.Overwrite.Safe
    for
      root <- corpus.toRight(NonEmptyVector.one(Problem.Unconfigured))
      directory <- root
        .confined(asked.dir.fold(Root(""))(Root.lift.carried(_)))
        .toRight(NonEmptyVector.one(Problem.Outside))
      files <- Files.existing(Location.CorpusFolder, root)
      _ <-
        if !files.exists(directory) then
          Left(NonEmptyVector.one(StorageProblem.Missing(Location.CorpusFolder, directory)))
        else if files.plain(directory) then
          Left(NonEmptyVector.one(StorageProblem.NotADirectory(Location.CorpusFolder, directory)))
        else Right(())
      report <- NoteSeed(files, NoteFiles(files, format, measure, largest), notes, sources)
        .run(directory, overwrite, Creator.Manual(Creator.Part.Unrecorded))
    yield imported(report)

  private def imported(report: NoteSeed.Report): WireSource.Imported =
    val written = report.notes.collect { case NoteSeed.Result(_, Right(Import.Done.Written(_))) => () }
    WireSource.Imported(
      imported = WireSource.Imported.Count.lift.carried(Tally.of(written.size)),
      failed = report.notes.collect { case NoteSeed.Result(note, Left(problems)) =>
        WireSource.Imported.Failure.lift.carried(Line.of(note, problems.toVector.map(answers.wire(_).text)))
      },
      edgesResolved = WireSource.Imported.Count.lift.carried(report.resolved),
      skipped = report.notes.collect { case NoteSeed.Result(_, Right(Import.Done.Skipped(citekey))) =>
        WireCitekey.lift.carried(citekey)
      }
    )

object SeedControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case Unconfigured, Outside
    def outcome: Outcome = this match
      case Unconfigured => Outcome.Unavailable
      case Outside      => Outcome.Usage

  private object Tally extends Newtype[Int, Pure]:
    def of(count: Int): T = carry(count)

  private object Line extends Newtype[String, Pure]:
    def of(note: Key, problems: Vector[WireProblem.Text]): T =
      carry(s"${unwrap(lift.carried(note.name))}: ${problems.map(text => unwrap(lift.carried(text))).mkString("; ")}")
