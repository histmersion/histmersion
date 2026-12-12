package com.histmersion.domain.personal

import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class SeenSuite extends FunSuite:
  private def time(at: String): Personal.Time = Personal.Time.of(Clock.fixed(Instant.parse(at), ZoneOffset.UTC))

  test("the page's five boards are known by master's words, in master's order"):
    assertEquals(
      Seen.Window.values.toVector.map(_.board),
      Vector(
        Seen.Board("goals"),
        Seen.Board("tasks"),
        Seen.Board("approvals"),
        Seen.Board("acquire"),
        Seen.Board("log")
      )
    )
    assertEquals(Seen.Window.of(Seen.Board("approvals")), Right(Seen.Window.Approvals))

  test("a board is read as master read it: trimmed and in lower case"):
    assertEquals(Seen.Window.of(Seen.Board(" Tasks ")), Right(Seen.Window.Tasks))
    assertEquals(Seen.Board(" Tasks ").normalised, Seen.Board("tasks"))

  test("a board the page does not have is refused as the caller's mistake, named as asked"):
    assertEquals(
      Seen.Window.of(Seen.Board("Jobs")),
      Left(NonEmptyVector.one(Seen.Problem.UnknownBoard(Seen.Board("Jobs"))))
    )
    assertEquals(Seen.Problem.UnknownBoard(Seen.Board("jobs")).outcome, Outcome.Usage)

  test("every board is answered, with its mark when it has one; a stored mark of another board is left out"):
    val marks =
      Map(Seen.Board("tasks") -> time("2026-12-04T09:00:00Z"), Seen.Board("jobs") -> time("2026-12-01T00:00:00Z"))
    assertEquals(
      Seen.marked(marks),
      Vector(
        Seen.Marked(window = Seen.Window.Goals, seen = None),
        Seen.Marked(window = Seen.Window.Tasks, seen = Some(time("2026-12-04T09:00:00Z"))),
        Seen.Marked(window = Seen.Window.Approvals, seen = None),
        Seen.Marked(window = Seen.Window.Acquire, seen = None),
        Seen.Marked(window = Seen.Window.Log, seen = None)
      )
    )

  test("a mark only moves forward"):
    assertEquals(Seen.later(None, time("2026-12-04T09:00:00Z")), time("2026-12-04T09:00:00Z"))
    assertEquals(
      Seen.later(Some(time("2026-12-04T09:00:00Z")), time("2026-12-04T08:00:00Z")),
      time("2026-12-04T09:00:00Z")
    )
    assertEquals(
      Seen.later(Some(time("2026-12-04T09:00:00Z")), time("2026-12-04T09:30:00Z")),
      time("2026-12-04T09:30:00Z")
    )
