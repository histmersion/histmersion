package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant
import java.util.UUID

final class HistorySuite extends FunSuite:
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def time: Bundle.Time = Bundle.Time.at(Instant.parse("2026-12-15T12:13:14Z"))
  private def later: Bundle.Time = Bundle.Time.at(Instant.parse("2026-12-15T12:13:15Z"))
  private def uid(value: Long): Id[Record] = Id.of[Record](UUID(0L, value))
  private def header(value: Long, at: Bundle.Time): History.Header = History.Header(
    Id.of[History.Merge](UUID(0L, value)),
    Id.of[Bundle](UUID(0L, value)),
    Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
    Bundle.Instance(Id.of[Origin](UUID(0L, 7L)), None),
    at,
    planHash = None,
    backup = None
  )
  private def merge(value: History.Header): History.Merge = History.Merge(
    value,
    Report(
      value.bundleId,
      value.from,
      Report.Status.Applied,
      counts = Vector.empty,
      problems = Vector.empty,
      notes = Vector.empty,
      Some(value.id),
      Some(Vector.empty),
      Report.Mode.Imported(Report.Preview.Apply, Report.Count(0), Vector.empty, None)
    ),
    None
  )
  private def entry(foreign: Long, local: Long, kind: Kind, merge: Id[History.Merge], at: Bundle.Time): History.Entry =
    History.Entry(
      foreignUid = uid(foreign),
      kind,
      merge,
      BundlePlan.Rev("foreign"),
      localUid = uid(local),
      Some(BundlePlan.Rev("local")),
      BundlePlan.Decision.FastForward,
      at
    )

  test("merge histories retain descending instants and unsigned UUID ties under different insertion orders"):
    val first = header(1L, time)
    val second = header(2L, time)
    val high = header(Long.MinValue, time)
    val newest = header(3L, later)
    val inputs = Vector(first, high, newest, second).map(merge)
    val forward = accepted(History.State.of(inputs, Map.empty, Vector.empty))
    val backward = accepted(History.State.of(inputs.reverse, Map.empty, Vector.empty))
    val expected = Vector(newest.id, high.id, second.id, first.id)
    assertEquals(forward.listed(Bundle.PageSize(4)).map(_.header.id), expected)
    assertEquals(backward.listed(Bundle.PageSize(4)), forward.listed(Bundle.PageSize(4)))
    assertEquals(forward.listed(Bundle.PageSize(2)).map(_.header.id), expected.take(2))
    assertEquals(forward.matching(Id.Prefix("00000000")).map(_.header.id), expected.take(2))
    assertEquals(forward.matching(Id.Prefix("ffffffff")), Vector.empty)

  test("remembered decisions use code-point order for punctuation, case, accents and supplementary Unicode"):
    val parent = header(1L, time)
    val choice = PlanQuestions.Choice(PlanQuestions.Alternative.KeepLeft, None)
    val issues = Vector(
      PlanQuestions.Id("𐀀"),
      PlanQuestions.Id("a"),
      PlanQuestions.Id("é"),
      PlanQuestions.Id("Z"),
      PlanQuestions.Id("\ue000"),
      PlanQuestions.Id("."),
      PlanQuestions.Id("A")
    )
    val decisions = issues.map(issue => issue -> History.Remembered(parent.id, choice)).toMap
    val state = accepted(History.State.of(Vector(merge(parent)), decisions, Vector.empty))
    val remembered = state.detail(parent.id) match
      case Some((_, _, answers)) => answers
      case None                  => fail("missing merge")
    assertEquals(
      remembered.map(_.issue),
      Vector(
        PlanQuestions.Id("."),
        PlanQuestions.Id("A"),
        PlanQuestions.Id("Z"),
        PlanQuestions.Id("a"),
        PlanQuestions.Id("é"),
        PlanQuestions.Id("\ue000"),
        PlanQuestions.Id("𐀀")
      )
    )
    assertEquals(state.detail(Id.of[History.Merge](UUID(0L, 99L))), None)

  test("ledger queries preserve recent and kind ranks, UID aliases and primary-key ties before applying the cap"):
    val parent = header(1L, time)
    val other = header(2L, time)
    val a = entry(foreign = 1L, local = 7L, Kind.Source, parent.id, time)
    val b = entry(foreign = 2L, local = 8L, Kind.Event, parent.id, time)
    val c = entry(foreign = 3L, local = 9L, Kind.Source, other.id, later)
    val state = accepted(History.State.of(Vector(merge(other), merge(parent)), Map.empty, Vector(c, b, a)))
    assertEquals(state.ledger(History.Filter.Recent, Bundle.PageSize(3)), Vector(c, a, b))
    assertEquals(state.ledger(History.Filter.Recent, Bundle.PageSize(1)), Vector(c))
    assertEquals(state.ledger(History.Filter.Merge(parent.id), Bundle.PageSize(3)), Vector(b, a))
    assertEquals(state.ledger(History.Filter.Uid(uid(7L), Set(uid(3L))), Bundle.PageSize(3)), Vector(c, a))
    assertEquals(state.listed(Bundle.PageSize(2)).map(_.ledgerRows), Vector(Report.Count(1), Report.Count(2)))

  test("history construction refuses duplicate keys, missing merge parents and inconsistent report identity"):
    val parent = header(1L, time)
    val value = merge(parent)
    val orphan = entry(foreign = 1L, local = 7L, Kind.Source, Id.of[History.Merge](UUID(0L, 99L)), time)
    assert(History.State.of(Vector(value, value), Map.empty, Vector.empty).isLeft)
    assert(History.State.of(Vector(value), Map.empty, Vector(orphan)).isLeft)
    val row = entry(foreign = 1L, local = 7L, Kind.Source, parent.id, time)
    assert(History.State.of(Vector(value), Map.empty, Vector(row, row)).isLeft)
    val wrong = value.modify(_.report.bundleId).setTo(Id.of[Bundle](UUID(0L, 99L)))
    assert(History.State.of(Vector(wrong), Map.empty, Vector.empty).isLeft)
    assertEquals(History.State.empty.listed(Bundle.PageSize(1)), Vector.empty)

  test("references reject blanks and parse case-insensitive canonical merge prefixes"):
    assert(History.Reference.read(PlanQuestions.Text("  ")).isLeft)
    val reference = accepted(History.Reference.read(PlanQuestions.Text("  ABC-123  ")))
    val selected = accepted(History.Query.Merge.of(reference))
    assertEquals(selected.reference, History.Reference("ABC-123"))
    assertEquals(selected.prefix, Id.Prefix("abc-123"))
    assert(History.Query.Merge.of(History.Reference("%")).isLeft)
