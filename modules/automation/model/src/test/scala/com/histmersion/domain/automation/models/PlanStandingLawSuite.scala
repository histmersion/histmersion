package com.histmersion
package domain.automation.models

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}

import scala.util.Random

final class PlanStandingLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private val now = Spend.At.now(Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC))

  private def text(raw: String): Misread.Text = Misread.Text.of(raw)

  private val windows: Gen[PlanReading.Window] =
    for
      limit <- Gen.oneOf("claude", "codex")
      kind <- Gen.oneOf("five_hour", "seven_day", "300m")
      model <- Gen.option(Gen.oneOf("gpt-5", "gpt-5-codex"))
    yield PlanReading.Window(
      limit = PlanReading.Limit.lift.carried(text(limit)),
      kind = PlanReading.Kind.lift.carried(text(kind)),
      model = model.map(name => ModelRef.Model.lift.carried(text(name)))
    )

  private val readings: Gen[PlanReading] =
    for
      window <- windows
      used <- Gen.choose(0, 100)
      reset <- Gen.option(Gen.choose(-60L, 600L))
      rejected <- Gen.oneOf(PlanReading.Rejected.values.toVector)
      age <- Gen.choose(0L, 3_600L)
      source <- Gen.oneOf(PlanReading.Source.values.toVector)
    yield PlanReading(
      window = window,
      used = PlanReading.Percent.of(BigDecimal(used)),
      resetsAt = reset.map(minutes => Spend.At.later(now, minutes * 60)),
      rejected = rejected,
      observedAt = Spend.At.later(now, -age),
      source = source
    )

  private val sets: Gen[Vector[PlanReading]] = Gen.listOfN(12, readings).map(_.toVector)

  private val floors: Gen[PlanFloors] =
    Gen
      .mapOf(Gen.zip(Gen.oneOf("five_hour", "seven_day", "claude/five_hour", "300m"), Gen.choose(0, 90)))
      .map(map =>
        PlanFloors.Spec
          .floors(PlanFloors.Spec.of(map.map((key, floor) => s"$key=$floor").mkString(", ")))
          .getOrElse(fail("floors"))
      )

  private def rules(floor: PlanFloors, default: Int): PlanStanding.Rules =
    PlanStanding.Rules(
      floors = floor,
      default = PlanFloors.Floor.of(default),
      stale = PlanStanding.Seconds(600L),
      margin = PlanFloors.Floor.of(10)
    )

  private val states: Gen[PlanStanding.State] =
    for
      held <- Gen.oneOf(PlanStanding.Held.values.toVector)
      refusal <- Gen.option(Gen.option(Gen.choose(-30L, 30L)))
    yield PlanStanding.State(
      held = held,
      floors = None,
      refusal = refusal.map(until =>
        PlanStanding
          .Refusal(PlanStanding.Reason("limit reached"), until.map(minutes => Spend.At.later(now, minutes * 60)))
      ),
      planType = None
    )

  private def raised(floor: PlanFloors, by: Int): PlanFloors =
    PlanFloors.Spec
      .floors(
        PlanFloors.Spec.of(
          floor.byWindow
            .map((key, value) => s"${PlanFloors.Key.text(key)}=${(PlanFloors.Floor.percent(value) + by).min(100)}")
            .mkString(", ")
        )
      )
      .getOrElse(fail("raised"))

  test("readings: the newest per window wins, whatever order they arrive in"):
    holds(Prop.forAll(sets, Gen.long) { (set, seed) =>
      val shuffled = Random(seed).shuffle(set)
      val newest = PlanReading.newest(set)
      newest == PlanReading.newest(shuffled) &&
      newest.map(_.window).distinct == newest.map(_.window) &&
      set.forall(reading =>
        newest.exists(kept =>
          kept.window == reading.window && !Spend.At.before(earlier = kept.observedAt, later = reading.observedAt)
        )
      )
    })

  test("an older observation of a window never changes the verdict"):
    holds(Prop.forAll(sets, readings, states, floors) { (set, extra, state, floor) =>
      val older = PlanReading(
        extra.window,
        extra.used,
        extra.resetsAt,
        extra.rejected,
        Spend.At.later(now, -100_000L),
        extra.source
      )
      val withWindow = set.filter(_.window == extra.window).nonEmpty
      !withWindow ||
      PlanStanding.of(set :+ older, state, rules(floor, 10), now, None) ==
        PlanStanding.of(set, state, rules(floor, 10), now, None)
    })

  test("the verdict does not depend on the order the readings were recorded in"):
    holds(Prop.forAll(sets, states, floors, Gen.long) { (set, state, floor, seed) =>
      PlanStanding.of(Random(seed).shuffle(set), state, rules(floor, 10), now, None) ==
        PlanStanding.of(set, state, rules(floor, 10), now, None)
    })

  test("a hold blocks whatever the readings say, and no reading clears it; an active refusal neither"):
    holds(Prop.forAll(sets, states, floors) { (set, state, floor) =>
      val held = PlanStanding.State(PlanStanding.Held.Held, state.floors, state.refusal, state.planType)
      val standing = PlanStanding.of(set, held, rules(floor, 0), now, None)
      val refused = state.refusal.filter(_.active(now)).forall { _ =>
        PlanStanding.of(set, state, rules(floor, 0), now, None).use == PlanStanding.Use.Blocked
      }
      standing.use == PlanStanding.Use.Blocked && standing.verdict == PlanStanding.Verdict
        .Blocked(Vector(PlanStanding.Why.Held), None) &&
      refused && PlanStanding.need(set, held, rules(floor, 0), now, None).isEmpty
    })

  test("floors are monotone: raising a floor never makes a blocked pool usable"):
    holds(Prop.forAll(sets, states, floors, Gen.choose(0, 50), Gen.choose(0, 40)) { (set, state, floor, by, default) =>
      val lower = PlanStanding.of(set, state, rules(floor, default), now, None)
      val higher = PlanStanding.of(set, state, rules(raised(floor, by), (default + by).min(100)), now, None)
      lower.use == PlanStanding.Use.Usable || higher.use == PlanStanding.Use.Blocked
    })

  test("a fresh reading is refreshed only when no reading is known, or every blocking window is stale above its floor"):
    holds(Prop.forAll(sets, states, floors) { (set, state, floor) =>
      val standing = PlanStanding.of(set, state, rules(floor, 10), now, None)
      PlanStanding.need(set, state, rules(floor, 10), now, None) match
        case Some(PlanStanding.Need.NoReading) => standing.windows.isEmpty
        case Some(PlanStanding.Need.StaleOnly) =>
          standing.use == PlanStanding.Use.Blocked && standing.windows.forall(window =>
            window.blocking.isEmpty || window.staleness == PlanStanding.Staleness.Stale
          )
        case None => true
    })

  test("the floors' text reads back to the same floors"):
    holds(Prop.forAll(floors)(floor => PlanFloors.Spec.floors(floor.spec) == Right(floor)))

  test("master's floors: a window's own floor, else its kind's, else the default; out of range and unnamed refused"):
    val floor = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25, claude/seven_day=20%")).getOrElse(fail("read"))
    val window = PlanReading.Window(PlanReading.Limit("claude"), PlanReading.Kind("seven_day"), None)
    assertEquals(floor.of(window, PlanFloors.Floor.of(10)), PlanFloors.Floor.of(20))
    assertEquals(
      floor.of(
        PlanReading.Window(PlanReading.Limit("codex"), PlanReading.Kind("five_hour"), None),
        PlanFloors.Floor.of(10)
      ),
      PlanFloors.Floor.of(25)
    )
    assertEquals(
      floor.of(PlanReading.Window(PlanReading.Limit("codex"), PlanReading.Kind("300m"), None), PlanFloors.Floor.of(10)),
      PlanFloors.Floor.of(10)
    )
    assert(PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=101")).isLeft)
    assert(PlanFloors.Spec.floors(PlanFloors.Spec("=25")).isLeft)
    assert(PlanFloors.Spec.floors(PlanFloors.Spec("five_hour")).isLeft)
