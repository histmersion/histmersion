package com.histmersion
package util.data.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Diff3, Kind, MergePlanner, PlanMerge, PlanQuestions, PlanRelabels, Report}
import util.database.{DatabaseProblem, Schema}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.UUID

final class ReportRowSuite extends FunSuite:
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def row: ReportRow = ReportRow(
    Id.of[Bundle](UUID(0L, 7L)),
    ReportRow.Instance(Id.of[Origin](UUID(0L, 9L)), None),
    applied = true,
    counts = Vector.empty,
    problems = Vector.empty,
    notes = Vector(PlanQuestions.Text("😀\n\n")),
    mergeId = None,
    issues = Some(Vector.empty),
    dryRun = Some(false),
    blobs = Some(Report.Count(3)),
    conflicts = Some(Vector.empty),
    planHash = None,
    backup = None,
    tally = None,
    reviews = None,
    logEntry = None,
    replanChanges = None
  )
  private def tally: ReportRow.Tally = ReportRow.Tally(
    sourcesMerged = Report.Count(1),
    sourcesByScore = Report.Count(2),
    sourcesRenamed = Report.Count(3),
    aliases = Report.Count(4),
    findingsMerged = Report.Count(5),
    assetsMerged = Report.Count(6),
    attestationsReanchored = Report.Count(7),
    attestationsDropped = Report.Count(8),
    selfLoopsDropped = Report.Count(9),
    articlesThreeWay = Report.Count(10),
    articlesFastForward = Report.Count(11),
    articlesBoth = Report.Count(12),
    articlesFromFile = Report.Count(13),
    eventsMerged = Report.Count(14),
    goalsMerged = Report.Count(15),
    queueMerged = Report.Count(16),
    redirects = Report.Count(17),
    placesMerged = Report.Count(18),
    periodsMerged = Report.Count(19)
  )
  private def applied: ReportRow = row
    .modify(_.dryRun)
    .setTo(None)
    .modify(_.blobs)
    .setTo(None)
    .modify(_.conflicts)
    .setTo(None)
    .modify(_.planHash)
    .setTo(Some(MergePlanner.Hash("a")))
    .modify(_.tally)
    .setTo(Some(tally))
  private def invalid: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merges"), Schema.Column("report")))

  test("stored imported and applied reports keep their distinct fields and all tally counters"):
    val imported = accepted(ReportRow.Json.parsed(ReportRow.Json.encoded(row)))
    assertEquals(imported.notes, Vector(PlanQuestions.Text("😀\n\n")))
    assertEquals(imported.mode, Report.Mode.Imported(Report.Preview.Apply, Report.Count(3), Vector.empty, None))
    val result = accepted(ReportRow.Json.parsed(ReportRow.Json.encoded(applied)))
    result.mode match
      case Report.Mode.Applied(hash, backup, counts, reviews, logEntry, changes) =>
        assertEquals(hash, MergePlanner.Hash("a"))
        assertEquals(backup, None)
        assertEquals(counts.size, 19)
        assertEquals(counts(PlanMerge.Count.SourcesMerged), Report.Count(1))
        assertEquals(counts(PlanMerge.Count.PeriodsMerged), Report.Count(19))
        assertEquals(reviews, None)
        assertEquals(logEntry, None)
        assertEquals(changes, None)
      case Report.Mode.Imported(_, _, _, _) => fail("expected applied report")

  test("a damaged discriminator or incomplete variant is refused instead of falling back"):
    val damaged = Vector(
      row.modify(_.blobs).setTo(None),
      row.modify(_.conflicts).setTo(None),
      row.modify(_.dryRun).setTo(None),
      applied.modify(_.planHash).setTo(None),
      applied.modify(_.blobs).setTo(Some(Report.Count(0)))
    )
    damaged.foreach(value => assertEquals(ReportRow.Json.parsed(ReportRow.Json.encoded(value)), Left(invalid)))

  test("malformed JSON and unknown fields are contextual stored-data refusals"):
    val malformed = Vector(ReportRow.Json("{"), ReportRow.Json("[]"), ReportRow.Json("null"), ReportRow.Json("{}"))
    malformed.foreach(value => assertEquals(ReportRow.Json.parsed(value), Left(invalid)))
    val extra = Raw.extra(ReportRow.Json.encoded(row))
    assertEquals(ReportRow.Json.parsed(extra), Left(invalid))

  test("stored issue details preserve text, alternatives, conditions and decisions without live planner state"):
    val question = ReportRow.Question(
      PlanQuestions.Id("O-😀"),
      kind = PlanQuestions.Text("body-differs"),
      severity = PlanQuestions.Text("blocking"),
      entity = Record.Kind("source"),
      title = PlanQuestions.Text("replace body"),
      left = Some(ReportRow.Side(Id.of[Record](UUID(0L, 1L)), PlanRelabels.Label("left"), Vector.empty)),
      right = None,
      why = Vector(PlanQuestions.Text("reason")),
      options = Vector(PlanQuestions.Text("file"), PlanQuestions.Text("keep-left")),
      suggested = Some(PlanQuestions.Text("keep-left")),
      condition = Some(ReportRow.Condition(PlanQuestions.Id("S-parent"), PlanQuestions.Text("both"))),
      decision = Some(PlanQuestions.Text("file:replacement.md")),
      decidedBy = Some(PlanQuestions.Text("remembered")),
      detail = Some(
        ReportRow.Detail(
          Vector(ReportRow.Field(PlanQuestions.Text("body"), left = None, right = Some(PlanQuestions.Text("new")))),
          Some(
            ReportRow.Comparison(
              None,
              left = Diff3.Text("one\n\n"),
              right = Diff3.Text("two\n"),
              Vector(
                ReportRow.Hunk(
                  conflict = true,
                  base = Vector.empty,
                  left = Vector(Diff3.Line("one")),
                  right = Vector(Diff3.Line("two"))
                )
              )
            )
          ),
          None
        )
      )
    )
    val result =
      accepted(ReportRow.Json.parsed(ReportRow.Json.encoded(row.modify(_.issues).setTo(Some(Vector(question))))))
    val found = result.issues.toVector.flatten
    assertEquals(found.map(_.entity), Vector(Kind.Source))
    assertEquals(found.map(_.kind), Vector(PlanQuestions.Kind.BodyDiffers))
    assertEquals(found.flatMap(_.decision.map(_.by)), Vector(PlanQuestions.DecidedBy.Remembered))
    assertEquals(found.flatMap(_.detail.flatMap(_.text.map(_.left))), Vector(Diff3.Text("one\n\n")))
    assertEquals(found.flatMap(_.condition.map(_.when)), Vector(PlanQuestions.Alternative.Both))
    val encoded = accepted(ReportRow.imported(result))
    assertEquals(accepted(ReportRow.Json.parsed(ReportRow.Json.encoded(encoded))), result)
    assertEquals(question.modify(_.kind).setTo(PlanQuestions.Text("unknown")).model, Left(invalid))

  test("diagnostic metadata survives the owned stored shape"):
    val notice = ReportRow.Notice(
      group = PlanQuestions.Text("data"),
      kind = PlanQuestions.Text("example"),
      Json.fromString("kept"),
      text = PlanQuestions.Text("message")
    )
    val result = accepted(ReportRow.Json.parsed(ReportRow.Json.encoded(row.modify(_.problems).setTo(Vector(notice)))))
    assertEquals(result.problems.map(_.data), Vector(Bundle.Payload("\"kept\"")))

  private object Raw extends Newtype[String, Pure]:
    def extra(value: ReportRow.Json): ReportRow.Json =
      ReportRow.Json.lift.carried(carry(unwrap(lift.carried(value)).dropRight(1) + ",\"extra\":true}"))
