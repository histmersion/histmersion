package com.histmersion.domain.personal

import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

abstract class SeenServiceContract extends FunSuite:
  protected def withService[A](clock: Clock)(use: SeenService => A): A

  private def now: Instant = Instant.parse("2026-12-04T10:15:30.123456Z")

  private def service[A](use: SeenService => A): A = withService(Clock.fixed(now, ZoneOffset.UTC))(use)

  private def time(at: String): Personal.Time = Personal.Time.of(Clock.fixed(Instant.parse(at), ZoneOffset.UTC))

  private val atlas = Seen.Board("atlas-suite")
  private val ledger = Seen.Board("ledger-suite")

  private def ours(marks: Map[Seen.Board, Personal.Time]): Map[Seen.Board, Personal.Time] =
    marks.filter((board, _) => board == atlas || board == ledger)

  test("a board is seen at the time asked, and only ever later"):
    service { seen =>
      val result =
        for
          first <- seen.mark(atlas, Some(time("2026-12-04T09:00:00Z")))
          earlier <- seen.mark(atlas, Some(time("2026-12-04T08:00:00Z")))
          later <- seen.mark(atlas, Some(time("2026-12-04T09:30:00Z")))
          marks <- seen.marks()
        yield (first, earlier, later, ours(marks))
      assertEquals(
        result,
        Right(
          (
            time("2026-12-04T09:00:00Z"),
            time("2026-12-04T09:00:00Z"),
            time("2026-12-04T09:30:00Z"),
            Map(atlas -> time("2026-12-04T09:30:00Z"))
          )
        )
      )
    }

  test("a board marked without a time is seen now, apart from the others"):
    service { seen =>
      val result =
        for
          _ <- seen.mark(atlas, Some(time("2026-12-04T09:00:00Z")))
          marked <- seen.mark(ledger, None)
          marks <- seen.marks()
        yield (marked, ours(marks))
      assertEquals(
        result,
        Right(
          (
            Personal.Time.of(Clock.fixed(now, ZoneOffset.UTC)),
            Map(atlas -> time("2026-12-04T09:00:00Z"), ledger -> Personal.Time.of(Clock.fixed(now, ZoneOffset.UTC)))
          )
        )
      )
    }
