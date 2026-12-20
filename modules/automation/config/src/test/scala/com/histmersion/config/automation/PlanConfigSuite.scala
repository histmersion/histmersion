package com.histmersion
package config.automation

import domain.automation.models.{PlanFloors, PlanRefresh}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PlanConfigSuite extends FunSuite:
  private def read(refresh: String, appServer: String, floors: String): Either[String, PlanRefresh.Settings] =
    PlanConfig
      .settings(
        ConfigFactory.parseString(
          s"""histmersion.agents {
             |  quota {
             |    stale-minutes = 10, default-floor = 10, margin = 10, poll-seconds = 60
             |    claude-plan { floors = "$floors", max-calls-in-flight = 1, refresh = $refresh, probe-model = "haiku" }
             |    chatgpt-plan { floors = "300m=25, 10080m=20", max-calls-in-flight = 1 }
             |    fallthrough = ""
             |  }
             |  providers {
             |    claude-code { limit-cooldown-minutes = 60 }
             |    codex { app-server = $appServer }
             |  }
             |}""".stripMargin
        )
      )
      .left
      .map(_.getMessage)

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
