package com.histmersion
package server

import domain.automation.models.{ModelCooldown, ModelCooldownService, ModelRef, Spend}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

import scala.util.Random

trait ModelCooldownServiceContract extends FunSuite:
  protected def withCooldowns[A](use: ModelCooldownService => A): A

  private def at(instant: String): Spend.At = Spend.At.now(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC))

  private val sonnet = ModelRef(ModelRef.Provider("anthropic"), ModelRef.Model("sonnet"))
  private val qwen = ModelRef(ModelRef.Provider("local"), ModelRef.Model("qwen"))
  private val codex = ModelRef(ModelRef.Provider("codex"), ModelRef.Model("gpt-5"))
  private val now = at("2026-12-20T12:00:00Z")

  private def resting(ref: ModelRef, until: String, since: String): ModelCooldown =
    ModelCooldown(model = ref, until = at(until), since = at(since))

  test("cool-downs: each model's newest report is kept whatever order the reports arrive in"):
    val reports = Vector(
      resting(sonnet, until = "2026-12-20T13:00:00Z", since = "2026-12-20T11:00:00Z"),
      resting(sonnet, until = "2026-12-20T12:30:00Z", since = "2026-12-20T11:30:00Z"),
      resting(sonnet, until = "2026-12-20T12:45:00Z", since = "2026-12-20T11:30:00Z"),
      resting(qwen, until = "2026-12-20T12:10:00Z", since = "2026-12-20T11:50:00Z"),
      resting(codex, until = "2026-12-20T14:00:00Z", since = "2026-12-20T11:55:00Z")
    )
    val expected = Vector(
      resting(sonnet, until = "2026-12-20T12:45:00Z", since = "2026-12-20T11:30:00Z"),
      resting(codex, until = "2026-12-20T14:00:00Z", since = "2026-12-20T11:55:00Z"),
      resting(qwen, until = "2026-12-20T12:10:00Z", since = "2026-12-20T11:50:00Z")
    ).sortBy(_.model)
    (0 until 6).foreach { seed =>
      withCooldowns { cooldowns =>
        Random(seed.toLong).shuffle(reports).foreach(report => assertEquals(cooldowns.cool(report), Right(())))
        assertEquals(cooldowns.cooling(now), Right(expected), s"seed $seed")
      }
    }

  test("cool-downs: listed by model, and a rest ends at its time"):
    withCooldowns { cooldowns =>
      val first = resting(qwen, until = "2026-12-20T12:10:00Z", since = "2026-12-20T11:50:00Z")
      val second = resting(codex, until = "2026-12-20T14:00:00Z", since = "2026-12-20T11:55:00Z")
      assertEquals(cooldowns.cool(first), Right(()))
      assertEquals(cooldowns.cool(second), Right(()))
      assertEquals(cooldowns.cooling(now), Right(Vector(second, first)))
      assertEquals(cooldowns.cooling(at("2026-12-20T12:10:00Z")), Right(Vector(second)))
      assertEquals(cooldowns.cooling(at("2026-12-20T14:00:00Z")), Right(Vector.empty))
    }

  test("cool-downs: a lift removes exactly the rest it read; a newer report made since stays"):
    withCooldowns { cooldowns =>
      val read = resting(sonnet, until = "2026-12-20T13:00:00Z", since = "2026-12-20T11:00:00Z")
      val newer = resting(sonnet, until = "2026-12-20T13:30:00Z", since = "2026-12-20T11:45:00Z")
      assertEquals(cooldowns.cool(read), Right(()))
      assertEquals(cooldowns.cool(newer), Right(()))
      assertEquals(cooldowns.lift(read), Right(()))
      assertEquals(cooldowns.cooling(now), Right(Vector(newer)))
      assertEquals(cooldowns.lift(newer), Right(()))
      assertEquals(cooldowns.cooling(now), Right(Vector.empty))
      assertEquals(cooldowns.lift(newer), Right(()))
    }

  test("cool-downs: an ended rest is replaced by the next report of the same model"):
    withCooldowns { cooldowns =>
      val ended = resting(qwen, until = "2026-12-20T11:00:00Z", since = "2026-12-20T10:00:00Z")
      val again = resting(qwen, until = "2026-12-20T12:20:00Z", since = "2026-12-20T11:59:00Z")
      assertEquals(cooldowns.cool(ended), Right(()))
      assertEquals(cooldowns.cooling(now), Right(Vector.empty))
      assertEquals(cooldowns.cool(again), Right(()))
      assertEquals(cooldowns.cooling(now), Right(Vector(again)))
    }
