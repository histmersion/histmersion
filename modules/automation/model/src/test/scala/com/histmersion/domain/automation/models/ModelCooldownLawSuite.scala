package com.histmersion
package domain.automation.models

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}

final class ModelCooldownLawSuite extends FunSuite:
  private val now = Spend.At.now(Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC))
  private val ref = ModelRef(ModelRef.Provider("anthropic"), ModelRef.Model("sonnet"))

  private def resting(until: Long, since: Long): ModelCooldown =
    ModelCooldown(model = ref, until = Spend.At.later(now, until), since = Spend.At.later(now, since))

  private val cooldowns: Gen[ModelCooldown] =
    for
      since <- Gen.choose(-7_200L, 0L)
      length <- Gen.choose(0L, 7_200L)
    yield resting(until = since + length, since = since)

  private def held(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  extension (kept: ModelCooldown)
    private def join(offered: ModelCooldown): ModelCooldown = ModelCooldown.newer(kept = kept, offered = offered)

  test("law: the newer report is a join, so concurrent reports settle the same in any order"):
    held(Prop.forAll(cooldowns, cooldowns, cooldowns) { (a, b, c) =>
      a.join(b) == b.join(a) && a.join(b).join(c) == a.join(b.join(c)) && a.join(a) == a
    })

  test("law: the newer report is the later one, a tie on the report kept by the later end"):
    held(Prop.forAll(cooldowns, cooldowns) { (a, b) =>
      val kept = a.join(b)
      Vector(a, b).forall(each =>
        Ordering[(Spend.At, Spend.At)].lteq((each.since, each.until), (kept.since, kept.until))
      )
    })

  test("law: the resting list is ordered by model and holds only the rests still running"):
    val models = Gen.oneOf(
      ref,
      ModelRef(ModelRef.Provider("local"), ModelRef.Model("qwen")),
      ModelRef(ModelRef.Provider("codex"), ModelRef.Model("gpt-5")),
      ModelRef(ModelRef.Provider("openai"), ModelRef.Model("o4"))
    )
    val entries = Gen.listOf(
      for
        model <- models
        cooldown <- cooldowns
      yield cooldown.modify(_.model).setTo(model)
    )
    held(Prop.forAll(entries) { listed =>
      val shown = ModelCooldown.resting(listed, now)
      shown.map(_.model) == shown.map(_.model).sorted &&
      shown.forall(_.rest(now) == ModelCooldown.Rest.Resting) &&
      listed.count(_.rest(now) == ModelCooldown.Rest.Resting) == shown.length
    })

  test("a rest ends at its time: resting strictly before it, not at it or after"):
    val cooldown = resting(until = 60L, since = 0L)
    assertEquals(cooldown.rest(Spend.At.later(now, 59L)), ModelCooldown.Rest.Resting)
    assertEquals(cooldown.rest(Spend.At.later(now, 60L)), ModelCooldown.Rest.Ended)
    assertEquals(cooldown.rest(Spend.At.later(now, 61L)), ModelCooldown.Rest.Ended)

  test("only a usable reading observed after the limit was reported lifts a rest"):
    val cooldown = resting(until = 3_600L, since = 0L)
    val usable = ModelCooldown.PoolUsable.Usable
    assertEquals(cooldown.lift(Some(Spend.At.later(now, 1L)), usable), ModelCooldown.Lift.Lifted)
    assertEquals(cooldown.lift(Some(now), usable), ModelCooldown.Lift.Kept)
    assertEquals(cooldown.lift(Some(Spend.At.later(now, -1L)), usable), ModelCooldown.Lift.Kept)
    assertEquals(cooldown.lift(None, usable), ModelCooldown.Lift.Kept)
    assertEquals(
      cooldown.lift(Some(Spend.At.later(now, 1L)), ModelCooldown.PoolUsable.Unusable),
      ModelCooldown.Lift.Kept
    )

  test("a reported end still ahead is kept; one already past falls back to the configured rest"):
    val fallback = Spend.At.later(now, 3_600L)
    def reported(until: Spend.At): ModelCooldown =
      ModelCooldown.reported(model = ref, until = until, now = now, fallback = fallback)
    assertEquals(reported(Spend.At.later(now, 600L)), resting(until = 600L, since = 0L))
    assertEquals(reported(now), resting(until = 3_600L, since = 0L))
    assertEquals(reported(Spend.At.later(now, -600L)), resting(until = 3_600L, since = 0L))

  test("a reported rest keeps the microseconds the store keeps"):
    val precise = Spend.At.of(Instant.parse("2026-12-20T12:00:00.123456789Z"))
    val reported =
      ModelCooldown.reported(model = ref, until = Spend.At.later(precise, 60L), now = precise, fallback = precise)
    assertEquals(Spend.At.instant(reported.since), Instant.parse("2026-12-20T12:00:00.123456Z"))
    assertEquals(Spend.At.instant(reported.until), Instant.parse("2026-12-20T12:01:00.123456Z"))
