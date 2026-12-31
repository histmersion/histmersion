package com.histmersion
package domain.automation.models

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

final class AllowanceSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private def ref(wire: String): ModelRef =
    ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(Misread.Text.of(wire))).toOption.get

  private val sonnet = ref("claude-code:sonnet")
  private val qwen = ref("local:qwen2.5-coder:32b")

  private def limit(text: String): Limit =
    Limit.Spec.limit(Limit.Spec.lift.carried(Misread.Text.of(text))).toOption.get
  private def allowances(text: String) =
    Allowance.Spec.allowances(Allowance.Spec.lift.carried(Misread.Text.of(text)))
  private def reserve(percent: Int): Allowance.Reserve = Allowance.Reserve.of(percent).toOption.get

  private val hour = 3_600L
  private val origin = Instant.parse("2026-01-01T00:00:00Z")
  private def at(seconds: Long): Spend.At = Spend.At.of(origin.plusSeconds(seconds))
  private def spend(seconds: Long, tokens: Int, usd: String): Spend =
    Spend(at(seconds), tokensOf(tokens.toLong), usdOf(usd))
  private def tokensOf(count: Long): Usage.Tokens = Usage.Tokens.of(count)
  private def usdOf(amount: String): Price.Usd = Price.Usd.of(BigDecimal(amount))

  test("limits: tokens with k/M suffixes, usd with a word or a dollar sign"):
    assertEquals(limit("500k tokens/5h").amount, Limit.Amount.of(BigDecimal(500_000)))
    assertEquals(limit("2M tokens/week").window, Window.Rolling(Window.Seconds.of(604_800L)))
    assertEquals(limit("$5/day").measure, Measure.Usd)
    assertEquals(limit("2.5 usd/day").amount, Limit.Amount.of(BigDecimal("2.5")))
    assertEquals(limit("1.5M tokens/5h").amount, Limit.Amount.of(BigDecimal(1_500_000)))

  test("limits: a fractional token count, a bad unit, no window, a non-positive amount are errors"):
    assertEquals(
      Limit.Spec.limit(Limit.Spec("1.5 tokens/5h")),
      Left(Misread.Unreadable(Misread.What.Amount, Misread.Text.of("1.5"), Misread.Text.all("500000")))
    )
    assertEquals(
      Limit.Spec.limit(Limit.Spec("5 euros/day")),
      Left(Misread.Unknown(Misread.What.Measure, Misread.Text.of("euros"), Misread.Text.all("tokens", "usd")))
    )
    assert(Limit.Spec.limit(Limit.Spec("5 usd")).isLeft)
    assert(Limit.Spec.limit(Limit.Spec("0 usd/day")).isLeft)
    assert(Limit.of(Limit.Amount.of(BigDecimal(-1)), Measure.Usd, Window.Day).isLeft)

  test("allowances: the config grammar, provider-wide targets, a reserve"):
    val read = allowances(
      "claude-code:* = 2M tokens/5h, 20M tokens/7d, reserve 20%; local:qwen2.5-coder:32b = 1 usd/day"
    ).toOption.get
    assertEquals(
      read.map(_.target),
      Vector(Allowance.Target.Provider(ModelRef.Provider("claude-code")), Allowance.Target.Model(qwen))
    )
    assertEquals(read(0).reserve, reserve(20))
    assertEquals(read(0).limits, Vector(limit("2M tokens/5h"), limit("20M tokens/7d")))
    assert(read(0).target.covers(sonnet) && !read(0).target.covers(qwen))
    assert(read(1).target.covers(qwen))
    assertEquals(allowances(""), Right(Vector.empty))

  test("allowances: every malformed entry is reported — a typo must not lift a cap"):
    val problems = allowances(
      "claude-code:* 2M tokens/5h; local:x = 3 bananas/day; local:y = 1 usd/day, reserve 120%"
    ).left.toOption.get.toVector
    assertEquals(
      problems,
      Vector(
        Misread.Unreadable(
          Misread.What.Allowance,
          Misread.Text.of("claude-code:* 2M tokens/5h"),
          Misread.Text.all("claude-code:* = 5 usd/day")
        ),
        Misread.Unknown(Misread.What.Measure, Misread.Text.of("bananas"), Misread.Text.all("tokens", "usd")),
        Misread.OutOfRange(
          Misread.What.Reserve,
          Misread.Text.of("120"),
          low = Some(Misread.Text.of("0")),
          high = Some(Misread.Text.of("99"))
        )
      )
    )
    assert(allowances("local:x = 1 usd/day; local:x = 2 usd/day").isLeft)
    assert(allowances("local:x = 1 usd/day, 2 usd/day").isLeft)

  test("a limit counts only its rolling window; usable while used < amount − reserve"):
    val tokens = limit("1000 tokens/1h")
    val now = at(10 * hour)
    val spends = Vector(
      spend(8 * hour, 900, "0"),
      spend(10 * hour - hour / 2, 600, "0"),
      spend(10 * hour - hour / 4, 100, "0")
    )
    val state = tokens.state(Allowance.Reserve.none, spends, now)
    assertEquals(state.used, BigDecimal(700))
    assertEquals(state.remaining, BigDecimal(300))
    assertEquals(state.usable, Limit.Usable.Usable)
    val kept = tokens.state(reserve(40), spends, now)
    assertEquals(kept.reserve, BigDecimal(400))
    assertEquals(kept.usable, Limit.Usable.Unusable)

  test("freesAt: when enough of the window's oldest spend has aged out"):
    val tokens = limit("1000 tokens/1h")
    val now = 10 * hour
    val spends = Vector(spend(now - 50 * 60, 600, "0"), spend(now - 10 * 60, 500, "0"))
    val state = tokens.state(Allowance.Reserve.none, spends, at(now))
    assertEquals(state.usable, Limit.Usable.Unusable)
    assertEquals(state.freesAt, Some(at(now + 10 * 60)))
    assertEquals(tokens.state(reserve(60), spends, at(now)).freesAt, Some(at(now + 50 * 60)))
    assertEquals(state.headroom, BigDecimal(0))

  test("usd limits sum cost; the verdict needs every limit and frees at the latest; headroom is the least left"):
    val day = limit("5 usd/1d")
    val hourly = limit("80000 tokens/1h")
    val now = 100 * hour
    val spends = Vector(spend(now - 20 * hour, 10, "4.5"), spend(now - 30 * 60, 90_000, "0.6"))
    val states =
      Vector(day.state(Allowance.Reserve.none, spends, at(now)), hourly.state(Allowance.Reserve.none, spends, at(now)))
    assertEquals(Limit.verdict(states), Limit.Verdict(Limit.Usable.Unusable, Some(at(now - 20 * hour + 86_400))))
    val fine = Vector(
      day.state(Allowance.Reserve.none, Vector.empty, at(now)),
      limit("100000 tokens/1h").state(reserve(10), Vector(spend(now - 1, 50_000, "0")), at(now))
    )
    assertEquals(Limit.verdict(fine), Limit.Verdict(Limit.Usable.Usable, None))
    assertEquals(Limit.headroom(fine), Limit.Headroom(tokens = Some(BigDecimal(40_000)), usd = Some(BigDecimal(5))))

  test("admitted: a limit's use as the ledger has it — settled and reserved used, usable while units are available"):
    val tokens = limit("1000 tokens/1h")
    val cap = Admissions.Cap(
      Admissions.Cap.Key("allowance local:* tokens/1h"),
      Measure.Tokens,
      Admissions.Units.cap(Measure.Tokens, BigDecimal(800)),
      Some(Window.Rolling(Window.Seconds.of(hour)))
    )
    def standing(settled: Long, reserved: Long): Admissions.Standing =
      Admissions.Standing(
        cap,
        settled = Admissions.Units.counted(BigInt(settled)),
        reserved = Admissions.Units.counted(BigInt(reserved)),
        available = Admissions.Units.counted((BigInt(800) - settled - reserved).max(BigInt(0)))
      )
    val under = Limit.admitted(tokens, reserve(20), Some(standing(settled = 500, reserved = 100)), Some(at(hour)))
    assertEquals(under.used, BigDecimal(600))
    assertEquals(under.remaining, BigDecimal(400))
    assertEquals(under.reserve, BigDecimal(200))
    assertEquals(under.usable, Limit.Usable.Usable)
    assertEquals(under.freesAt, None)
    val spent = Limit.admitted(tokens, reserve(20), Some(standing(settled = 900, reserved = 200)), Some(at(hour)))
    assertEquals(spent.used, BigDecimal(1100))
    assertEquals(spent.remaining, BigDecimal(0))
    assertEquals(spent.usable, Limit.Usable.Unusable)
    assertEquals(spent.freesAt, Some(at(hour)))
    val untouched = Limit.admitted(limit("2 usd/day"), Allowance.Reserve.none, None, None)
    assertEquals(
      (untouched.used, untouched.remaining, untouched.reserve, untouched.usable),
      (BigDecimal(0), BigDecimal(2), BigDecimal(0), Limit.Usable.Usable)
    )
    val usd =
      Admissions.Cap(Admissions.Cap.Key("usd"), Measure.Usd, Admissions.Units.cap(Measure.Usd, BigDecimal(2)), None)
    val half = Admissions.Standing(
      usd,
      settled = Admissions.Units.of(Measure.Usd, BigDecimal("0.5")),
      reserved = Admissions.Units.none,
      available = Admissions.Units.of(Measure.Usd, BigDecimal("1.5"))
    )
    assertEquals(Limit.admitted(limit("2 usd/day"), Allowance.Reserve.none, Some(half), None).used, BigDecimal("0.5"))

  test("a reserve as large as the limit never frees by itself"):
    val state = limit("10 usd/1h").state(reserve(99), Vector(spend(1, 0, "0.2")), at(2))
    assertEquals(state.usable, Limit.Usable.Unusable)
    assertEquals(state.freesAt, Some(at(1 + hour)))
    val never = Limit.State(
      state.limit,
      used = state.used,
      remaining = state.remaining,
      reserve = state.reserve,
      usable = state.usable,
      freesAt = None
    )
    assertEquals(Limit.verdict(Vector(never)), Limit.Verdict(Limit.Usable.Unusable, None))

  test("prices: per million tokens, cache reads and writes at their own rates, a free model, and a repeat refused"):
    val prices = Price.Spec.prices(Price.Spec("claude-opus=15/75; m=3/15/0.3/3.75; qwen=0/0")).toOption.get
    val usage = Usage(
      input = tokensOf(1_000_000),
      output = tokensOf(100_000),
      cacheRead = tokensOf(500_000),
      cacheWrite = tokensOf(100_000),
      reasoning = Usage.Tokens.none
    )
    assertEquals(prices(ModelRef.Model("m")).cost(usage), usdOf("3.225"))
    assertEquals(Billing.Metered(prices(ModelRef.Model("qwen"))).paid, Chain.Paid.Free)
    assertEquals(Billing.Metered(prices(ModelRef.Model("m"))).paid, Chain.Paid.Paid)
    assertEquals(Billing.Plan(Billing.Pool("claude-plan")).cost(usage), Price.Usd.none)
    assert(Price.Spec.prices(Price.Spec("m=1/2; m=3/4")).isLeft)
    assert(Price.Spec.prices(Price.Spec("m=1")).isLeft)
    assert(Price.Spec.prices(Price.Spec("m=-1/2")).isLeft)

  test("rounding: a USD amount becomes whole nano-dollars rounded up, so a bound never undercounts its cost"):
    holds(Prop.forAll(Gen.choose(0L, 10_000_000L), Gen.choose(0L, 10_000_000L)) { (smaller, extra) =>
      val low = BigDecimal(smaller) / BigDecimal(7_000_000)
      val high = low + BigDecimal(extra) / BigDecimal(13_000_000)
      val lowUnits = Admissions.Units.count(Admissions.Units.of(Measure.Usd, low))
      val highUnits = Admissions.Units.count(Admissions.Units.of(Measure.Usd, high))
      lowUnits <= highUnits && Measure.amount(Measure.Usd, lowUnits) >= low &&
      Measure.amount(Measure.Usd, lowUnits) - low < BigDecimal("0.000000001")
    })
