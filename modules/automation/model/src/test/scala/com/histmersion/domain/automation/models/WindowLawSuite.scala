package com.histmersion
package domain.automation.models

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Instant, LocalDate, ZoneOffset}

final class WindowLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private def at(text: String): Spend.At = Spend.At.of(Instant.parse(text))

  private val boundaries: Gen[Instant] =
    for
      year <- Gen.oneOf(2023, 2024, 2025, 2100, 2000)
      month <- Gen.choose(1, 12)
      first = LocalDate.of(year, month, 1)
      day <- Gen.oneOf(1, 2, first.lengthOfMonth() - 1, first.lengthOfMonth())
      offset <- Gen.oneOf(-1_000L, -1L, 0L, 1L, 999L, 3_599_000L, 86_399_999L)
    yield first.withDayOfMonth(day).atStartOfDay(ZoneOffset.UTC).toInstant.plusMillis(offset)

  private val moments: Gen[Instant] =
    Gen.oneOf(boundaries, Gen.choose(0L, 4_102_444_800_000L).map(Instant.ofEpochMilli))

  private val windows: Gen[Window] =
    Gen.oneOf(
      Gen.const(Window.Day),
      Gen.const(Window.Month),
      Gen.choose(60L, 7_776_000L).map(seconds => Window.Rolling(Window.Seconds.of(seconds)))
    )

  test("a spend counts exactly from its own time until the time its window frees it"):
    holds(Prop.forAll(windows, moments, moments) { (window, spent, now) =>
      val counted = window.counts(at = Spend.At.of(spent), now = Spend.At.of(now))
      val freed = Spend.At.instant(window.frees(Spend.At.of(spent)))
      counted == (!spent.isAfter(now) && now.isBefore(freed))
    })

  test("a window frees a spend strictly after it, and a calendar window on the next UTC midnight or month start"):
    holds(Prop.forAll(windows, moments) { (window, spent) =>
      val freed = Spend.At.instant(window.frees(Spend.At.of(spent)))
      val utc = freed.atZone(ZoneOffset.UTC)
      freed.isAfter(spent) && (window match
        case Window.Day        => utc.toLocalTime.toSecondOfDay == 0 && !freed.minusSeconds(86_400).isAfter(spent)
        case Window.Month      => utc.getDayOfMonth == 1 && utc.toLocalTime.toSecondOfDay == 0
        case Window.Rolling(_) => true)
    })

  test("once a spend stops counting it never counts again as time goes on"):
    holds(Prop.forAll(windows, moments, moments, Gen.choose(0L, 9_000_000_000L)) { (window, spent, now, later) =>
      val first = window.counts(at = Spend.At.of(spent), now = Spend.At.of(now))
      val second = window.counts(at = Spend.At.of(spent), now = Spend.At.of(now.plusMillis(later)))
      spent.isAfter(now) || first || !second
    })

  test("calendar days and months across boundaries, leap days and the year's end"):
    assertEquals(Window.Day.frees(at("2024-12-31T23:59:59Z")), at("2025-01-01T00:00:00Z"))
    assertEquals(Window.Day.frees(at("2025-01-01T00:00:00Z")), at("2025-01-02T00:00:00Z"))
    assertEquals(Window.Month.frees(at("2024-02-29T12:00:00Z")), at("2024-03-01T00:00:00Z"))
    assertEquals(Window.Month.frees(at("2025-02-28T23:59:59Z")), at("2025-03-01T00:00:00Z"))
    assertEquals(Window.Month.frees(at("2025-12-31T23:59:59.999Z")), at("2026-01-01T00:00:00Z"))
    assert(!Window.Day.counts(at = at("2025-01-01T23:59:59Z"), now = at("2025-01-02T00:00:00Z")))
    assert(Window.Day.counts(at = at("2025-01-02T00:00:00Z"), now = at("2025-01-02T00:00:00Z")))
    assert(Window.Month.counts(at = at("2025-03-01T00:00:00Z"), now = at("2025-03-31T23:59:59Z")))
    assert(!Window.Month.counts(at = at("2025-03-31T23:59:59Z"), now = at("2025-04-01T00:00:00Z")))
    assert(!Window.Day.counts(at = at("2025-01-02T00:00:01Z"), now = at("2025-01-02T00:00:00Z")))

  test("a rolling window counts what is strictly younger than its length"):
    val fiveHours = Window.Rolling(Window.Seconds.of(18_000L))
    assert(fiveHours.counts(at = at("2025-01-01T00:00:01Z"), now = at("2025-01-01T05:00:00Z")))
    assert(!fiveHours.counts(at = at("2025-01-01T00:00:00Z"), now = at("2025-01-01T05:00:00Z")))

  test("windows: names, n m|h|d|w, bounded to 1 minute .. 90 days, written back in the shortest exact unit"):
    def read(text: String) = Window.Text.rolling(Window.Text.lift.carried(Misread.Text.of(text)))
    assertEquals(read("5h"), Right(Window.Rolling(Window.Seconds.of(18_000L))))
    assertEquals(read("week").map(_.text), Right(Window.Text("7d")))
    assertEquals(read("2w").map(_.text), Right(Window.Text("14d")))
    assertEquals(read("month").map(_.text), Right(Window.Text("30d")))
    assertEquals(read("90m").map(_.text), Right(Window.Text("90m")))
    assert(read("0h").isLeft)
    assert(read("91d").isLeft)
    assert(read("30s").isLeft)
    assertEquals(
      read("fortnight"),
      Left(
        Misread.Unreadable(
          Misread.What.Window,
          Misread.Text.of("fortnight"),
          Misread.Text.all("hour", "day", "week", "month", "5h", "7d")
        )
      )
    )

  test("a rolling window's text reads back as the same window"):
    holds(Prop.forAll(Gen.choose(1L, 129_600L).map(_ * 60L)) { seconds =>
      val window = Window.Rolling(Window.Seconds.of(seconds))
      Window.Text.rolling(window.text) == Right(window)
    })
