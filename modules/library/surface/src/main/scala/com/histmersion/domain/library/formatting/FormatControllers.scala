package com.histmersion
package domain.library.formatting

import api.library.Citekey as WireCitekey
import api.library.formatting.{FormatIssue, FormatReport}
import api.library.sources.Source as WireSource
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.LibraryControllers
import domain.library.citations.{Articles, Edge}
import domain.library.sources.{Patch, Source, SourceService}
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

final class FormatControllers(sources: SourceService, articles: Articles, parser: Format.Parser):
  def issues(summary: Option[Source.Summary], notes: Option[Source.Notes]): Either[Problems, Vector[Format.Issue]] =
    val texts = summary.toVector.map(Format.Text.lift.carried(_)) ++ notes.toVector.map(Format.Text.lift.carried(_))
    val names = Format.Text.lookups(texts).map(Edge.Name.lift.carried(_))
    for
      linked <- sources.linked(names.flatMap(_.target))
      titled <- articles.titles(names)
    yield
      val known = linked.keys.map(Format.Text.lift.carried(_)).toSet
      val context = Format.Context(
        purpose = Format.Purpose.Source,
        resolved = Some(known ++ titled.keys.map(Format.Text.lift.carried(_))),
        citekeys = Some(known)
      )
      summary.toVector.flatMap(text =>
        Format.Text.checked(Format.Text.lift.carried(text), Format.Field.Summary, parser, context)
      ) ++ notes.toVector.flatMap(text =>
        Format.Text.checked(Format.Text.lift.carried(text), Format.Field.Notes, parser, context)
      )

  def shown(source: Source): Either[Problems, Vector[FormatIssue]] =
    issues(source.summary, source.notes).map(_.map(FormatWording.wire))

  def gate(
      summary: Option[Source.Summary],
      notes: Option[Source.Notes],
      strict: WireSource.Strict
  ): Either[Problems, Unit] =
    if strict == WireSource.Strict(literal = false) then Right(())
    else
      issues(summary, notes).flatMap(found =>
        NonEmptyVector
          .from(found.filter(_.severity == Format.Severity.Error))
          .map(errors => NonEmptyVector.one(Format.Refused(errors)))
          .toLeft(())
      )

  def lint(citekey: WireCitekey): Either[Problems, FormatReport] =
    for
      key <- LibraryControllers.parsed(citekey)
      source <- sources.get(key)
      found <- shown(source)
    yield FormatReport(
      subject = FormatReport.Subject.lift.carried(source.citekey),
      issues = found,
      fixed = Vector.empty,
      text = None
    )

  def fix(citekey: WireCitekey)(using Granted.LibraryWrite): Either[Problems, FormatReport] =
    for
      key <- LibraryControllers.parsed(citekey)
      source <- sources.get(key)
      summary = source.summary.map(text =>
        Format.Text.fixed(
          Format.Text.lift.carried(text),
          Format.Field.Summary,
          parser,
          Format.Context.source
        )
      )
      notes = source.notes.map(text =>
        Format.Text.fixed(
          Format.Text.lift.carried(text),
          Format.Field.Notes,
          parser,
          Format.Context.source
        )
      )
      done = lines(summary, Format.Field.Summary) ++ lines(notes, Format.Field.Notes)
      _ <- if done.isEmpty then Right(()) else patched(source, summary, notes)
      report <- lint(WireCitekey.lift.carried(source.citekey))
    yield FormatReport(report.subject, report.issues, done, None)

  private def lines(fixed: Option[Format.Fixed], field: Format.Field): Vector[FormatReport.Fixed] =
    val name = field match
      case Format.Field.Summary => "summary"
      case Format.Field.Notes   => "notes"
      case Format.Field.Body    => "body"
    fixed.toVector
      .flatMap(_.applied)
      .map(done =>
        FormatReport.Fixed.lift.carried(FormatWording.Line.of(s"$name: ${FormatWording.applied(done).shown}"))
      )

  private def patched(source: Source, summary: Option[Format.Fixed], notes: Option[Format.Fixed])(using
      Granted.LibraryWrite
  ): Either[Problems, Unit] =
    sources
      .patch(
        source.citekey,
        Patch(
          metadata = Patch.Metadata.unchanged,
          summary = summary.filter(_.applied.nonEmpty).map(fixed => Source.Summary.lift.carried(fixed.text)),
          body = None,
          notes = notes.filter(_.applied.nonEmpty).map(fixed => Source.Notes.lift.carried(fixed.text)),
          topics = None,
          regions = None,
          period = None,
          tags = None,
          findings = None,
          edges = None,
          expected = Some(source.updated)
        ),
        Creator.Manual(Creator.Part.Unrecorded)
      )
      .map(_ => ())
