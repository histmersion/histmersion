package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge, MergeHistory as WireHistory}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, History, MergeEncoding, MergePlanner, PlanMerge, PlanQuestions, Report}
import util.identity.Origin

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.util.{Locale, UUID}

final class MergeHistoryProjectionSuite extends FunSuite:
  private def encoding: MergeEncoding.Historical = MergeEncoding.Historical(ServerAnswers())
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def header: History.Header = History.Header(
    Id.of[History.Merge](UUID(0L, 1L)),
    Id.of[Bundle](UUID(0L, 2L)),
    Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
    Bundle.Instance(Id.of[Origin](UUID(0L, 3L)), None),
    Bundle.Time.now(TestComposition.clock),
    None,
    None
  )
  private def report: Report = Report(
    header.bundleId,
    header.from,
    Report.Status.Applied,
    Vector.empty,
    Vector.empty,
    Vector(PlanQuestions.Text("ę😀\n\n")),
    Some(header.id),
    Some(Vector.empty),
    Report.Mode.Imported(Report.Preview.Apply, Report.Count(4), Vector(PlanQuestions.Text("conflict")), None)
  )
  private def detail: History.Detail = History.Detail(
    History.Info(header, ledgerRows = Report.Count(2), redirects = Report.Count(3)),
    report,
    None,
    Vector.empty
  )

  test("imported history preserves its variant, counts, identity, conflicts and text"):
    val value = accepted(encoding.detail(detail))
    assertEquals(value.merge.ledgerRows, WireMerge.Count(2))
    assertEquals(value.merge.redirects, WireMerge.Count(3))
    assertEquals(value.applied, None)
    val imported = value.imported.getOrElse(fail("imported report"))
    assertEquals(imported.dryRun, WireBundle.Ok.failed)
    assertEquals(imported.applied, WireBundle.Ok.passed)
    assertEquals(imported.blobs, WireMerge.Count(4))
    assertEquals(imported.conflicts, Vector(WireMerge.Text("conflict")))
    assertEquals(imported.notes, Vector(WireMerge.Text("ę😀\n\n")))

  test("applied history preserves every tally field with its own value"):
    val tally = PlanMerge.Count.values.zipWithIndex.map((key, index) => key -> Quantity.count(index + 1)).toMap
    val mode = Report.Mode.Applied(
      MergePlanner.Hash("plan"),
      None,
      tally,
      Some(Vector.empty),
      Some(Report.LogEntry(7)),
      Some(Report.Count(0))
    )
    val value = accepted(encoding.detail(detail.modify(_.report.mode).setTo(mode)))
    assertEquals(value.imported, None)
    val applied = value.applied.getOrElse(fail("applied report"))
    assertEquals(applied.logEntry, Some(WireMerge.Count(7)))
    assertEquals(applied.replanChanges, Some(WireMerge.Count(0)))
    val json = DataOracle.json(writeToString(applied.tally))
    PlanMerge.Count.values.zipWithIndex.foreach { (key, index) =>
      val name = key.toString
      val field = name.take(1).toLowerCase(Locale.ROOT) + name.drop(1)
      assertEquals(DataOracle.field(json, field).asNumber.flatMap(_.toInt), Some(index + 1), field)
    }

  test("known historical payloads are typed and an unexposed payload refuses the whole detail"):
    val notice = Report.Notice(
      group = PlanQuestions.Text("Stored"),
      kind = PlanQuestions.Text("Unrecognised"),
      data = Bundle.Payload("{\"text\":\"kept\"}"),
      text = PlanQuestions.Text("message")
    )
    val value = accepted(encoding.detail(detail.modify(_.report.problems).setTo(Vector(notice))))
    assertEquals(value.imported.toVector.flatMap(_.problems).map(_.text.toString), Vector("message"))
    val unknown = notice.modify(_.kind).setTo(PlanQuestions.Text("Future"))
    assertEquals(
      encoding.detail(detail.modify(_.report.problems).setTo(Vector(unknown))).swap.toOption.map(_.toVector),
      Some(Vector(MergeEncoding.Historical.Unexposed(group = unknown.group, kind = unknown.kind)))
    )

  private object Quantity extends Newtype[Int, Pure]:
    def count(value: Int): Report.Count = Report.Count.lift.carried(carry(value))

  test("every frozen non-media historical detail has a complete typed wire view"):
    Vector("DataOracleSuite", "LibraryOracleSuite", "ResearchOracleSuite", "CatalogueOracleSuite").foreach { suite =>
      val requests = DataReplay
        .requests(suite)
        .filter(request =>
          request.method == "GET" &&
            request.path.startsWith("/api/merges/") && !request.path.contains("ledger")
        )
      assertEquals(requests.size, 1, suite)
      requests.foreach { request =>
        val original = String(DataReplay.expected(request).body.toArray, UTF_8)
        val expected = DataOracle.json(original)
        val value = readFromString[WireHistory.Detail](original)
        assertEquals(value.applied.toVector.flatMap(_.problems), Vector.empty)
        val actual = DomainPlanOracle.optionals(actual = DataOracle.json(writeToString(value)), expected = expected)
        assertEquals(writeToString(OracleAnswer.sorted(actual)), writeToString(OracleAnswer.sorted(expected)), suite)
      }
    }
