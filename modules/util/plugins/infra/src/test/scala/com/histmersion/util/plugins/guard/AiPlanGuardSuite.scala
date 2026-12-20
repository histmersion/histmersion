package com.histmersion
package util.plugins.guard

import plugin.api.{AiFailure, AiRuntime, Plugin}

import munit.FunSuite

import scala.util.Random

final class AiPlanGuardSuite extends FunSuite:
  private def window(named: (String, String), used: Double): AiRuntime.Plan.Window =
    AiRuntime.Plan.Window(
      AiRuntime.Plan.Window.Limit.of(named._1),
      AiRuntime.Plan.Window.Kind.of(named._2),
      None,
      AiRuntime.Plan.Window.Used.of(used),
      None,
      AiRuntime.Plan.Window.State.Allowed
    )

  private def plan(windows: Vector[AiRuntime.Plan.Window]): AiRuntime.Plan = AiRuntime.Plan(windows, None, None)

  test("law: a read whose every window is named with a finite, non-negative percent passes the guard unchanged"):
    val random = Random(22L)
    (1 to 1000).foreach { _ =>
      val read = plan(Vector.fill(random.nextInt(5))(window("claude" -> "five_hour", random.nextDouble() * 150.0)))
      assertEquals(AiCall.read(Right(read)), Right(Right(read)))
    }

  test("a negative, infinite or NaN percent, or a window with no limit or kind, is the plugin's invalid answer"):
    Vector(-0.5, Double.NaN, Double.PositiveInfinity).foreach { used =>
      assertEquals(
        AiCall.read(Right(plan(Vector(window("claude" -> "five_hour", 1.0), window("claude" -> "seven_day", used))))),
        Left(Plugin.Failure.Invalid(Plugin.Failure.Field("windows.used")))
      )
    }
    Vector(window(" " -> "five_hour", 1.0), window("claude" -> "", 1.0)).foreach { unnamed =>
      assertEquals(
        AiCall.read(Right(plan(Vector(unnamed)))),
        Left(Plugin.Failure.Invalid(Plugin.Failure.Field("windows")))
      )
    }

  test("the runtime's own failure passes through as the provider's answer"):
    val failure = AiFailure.Unsupported(AiFailure.Reason("this runtime reads no plan"))
    assertEquals(AiCall.read(Left(failure)), Right(Left(failure)))
