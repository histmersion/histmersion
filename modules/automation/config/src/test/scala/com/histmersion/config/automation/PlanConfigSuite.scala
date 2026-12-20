package com.histmersion
package config.automation

import domain.automation.models.{ModelRef, PlanFloors, PlanRefresh, ToolLoop}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PlanConfigSuite extends FunSuite:
  private def config(refresh: String, appServer: String, floors: String, timeouts: String) =
    ConfigFactory.parseString(
      s"""histmersion.agents {
         |  quota {
         |    stale-minutes = 10, default-floor = 10, margin = 10, poll-seconds = 60
         |    claude-plan {
         |      floors = "$floors", max-calls-in-flight = 1, refresh = $refresh, probe-model = "haiku"
         |      probe-max-tokens = 16, probe-timeout-seconds = $timeouts
         |    }
         |    chatgpt-plan { floors = "300m=25, 10080m=20", max-calls-in-flight = 1 }
         |    fallthrough = ""
         |  }
         |  providers {
         |    claude-code { limit-cooldown-minutes = 60 }
         |    codex { app-server = $appServer }
         |  }
         |  doctor-timeout-seconds = $timeouts
         |}""".stripMargin
    )

  private def read(refresh: String, appServer: String, floors: String): Either[String, PlanRefresh.Settings] =
    PlanConfig
      .settings(config(refresh = refresh, appServer = appServer, floors = floors, timeouts = "120"))
      .left
      .map(_.getMessage)

  test("the plan read's probe model, its output tokens and both reads' times, never under five seconds"):
    val probe = PlanConfig
      .probe(config(refresh = "auto", appServer = "true", floors = "five_hour=25", timeouts = "120"))
      .fold(error => fail(error.getMessage), identity)
    assertEquals(
      probe,
      PlanRefresh.Probe(
        ModelRef.Model("haiku"),
        ToolLoop.MaxTokens(16),
        PlanRefresh.Seconds(120L),
        PlanRefresh.Seconds(120L)
      )
    )
    val short = PlanConfig
      .probe(config(refresh = "auto", appServer = "true", floors = "five_hour=25", timeouts = "1"))
      .fold(error => fail(error.getMessage), identity)
    assertEquals((short.probeTimeout, short.readTimeout), (PlanRefresh.Seconds(5L), PlanRefresh.Seconds(5L)))

  test("the plan pools' floors, refresh modes, stale gap, poll interval and the limit's cool-down read from config"):
    val settings =
      read(refresh = "auto", appServer = "true", floors = "five_hour=25, seven_day=25").fold(fail(_), identity)
    assertEquals(settings.claude.mode, PlanRefresh.Mode.Auto)
    assertEquals(settings.chatgpt.mode, PlanRefresh.Mode.Auto)
    assertEquals(settings.gap, PlanRefresh.Seconds(600L))
    assertEquals(settings.poll, PlanRefresh.Seconds(60L))
    assertEquals(settings.cooldown, PlanRefresh.Seconds(3_600L))
    assertEquals(
      Right(settings.claude.floors),
      PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25, seven_day=25"))
    )
    val off = read(refresh = "off", appServer = "false", floors = "five_hour=25").fold(fail(_), identity)
    assertEquals((off.claude.mode, off.chatgpt.mode), (PlanRefresh.Mode.Off, PlanRefresh.Mode.Off))

  test("floors that do not read stop the settings"):
    assert(read(refresh = "auto", appServer = "true", floors = "five_hour=200").isLeft)
