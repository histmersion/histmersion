package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.data.backup.Backup
import util.identity.Origin

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class ReportSuite extends FunSuite:
  private def report: Report = Report(
    Id.of[Bundle](UUID(0L, 1L)),
    Bundle.Instance(Id.of[Origin](UUID(0L, 2L)), None),
    Report.Status.Applied,
    Vector.empty,
    Vector.empty,
    Vector(PlanQuestions.Text("preserved")),
    Some(Id.of[History.Merge](UUID(0L, 3L))),
    Some(Vector.empty),
    Report.Mode.Applied(
      MergePlanner.Hash("expected"),
      Some(Backup.File("before.dump")),
      Map(PlanMerge.Count.ArticlesThreeWay -> Report.Count(1)),
      Some(Vector(PlanQuestions.Text("review-me"))),
      Some(Report.LogEntry(7)),
      Some(Report.Count(0))
    )
  )

  test("history retains the pre-followup apply report while the job retains its complete result"):
    val actual = report.forHistory.fold(problems => fail(problems.toString), identity)
    assertEquals(actual.bundleId, report.bundleId)
    assertEquals(actual.notes, report.notes)
    assertEquals(actual.mergeId, None)
    assertEquals(
      actual.mode,
      Report.Mode.Applied(
        MergePlanner.Hash("expected"),
        Some(Backup.File("before.dump")),
        Map(PlanMerge.Count.ArticlesThreeWay -> Report.Count(1)),
        Some(Vector.empty),
        None,
        None
      )
    )
    assert(report.mergeId.nonEmpty)

  test("an import report cannot be recorded as an apply report"):
    val imported =
      report.modify(_.mode).setTo(Report.Mode.Imported(Report.Preview.Apply, Report.Count(0), Vector.empty, None))
    assertEquals(imported.forHistory.left.map(_.toVector), Left(Vector(History.Refused.InvalidState)))
