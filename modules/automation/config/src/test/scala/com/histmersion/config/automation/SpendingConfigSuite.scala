package com.histmersion
package config.automation

import domain.automation.models.PlanPool

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class SpendingConfigSuite extends FunSuite:
  private def read(claudeKey: String, opencodeLogin: String): Either[String, SpendingConfig.Read] =
    SpendingConfig
      .read(
        ConfigFactory.parseString(
          s"""histmersion.agents {
             |  budgets { run-usd = 2.0, run-tokens = 400000, pipeline-run-tokens = "review-article=1200000",
             |            cache-read-weight = 0.1, daily-usd = 10.0, monthly-usd = 150.0, call-overhead-tokens = 1024 }
             |  providers {
             |    claude-code { use-api-key = $claudeKey }
             |    codex { use-api-key = false }
             |    opencode { chatgpt-login = $opencodeLogin }
             |  }
             |}""".stripMargin
        )
      )
      .left
      .map(_.getMessage)

  test("the budgets, the call's overhead and which runtimes draw on a plan read from the agents block"):
    val plans = read(claudeKey = "false", opencodeLogin = "true").fold(fail(_), identity)
    assertEquals(
      plans.logins,
      PlanPool.Logins(claudeCode = PlanPool.Login.Plan, codex = PlanPool.Login.Plan, opencode = PlanPool.Login.Plan)
    )
    assertEquals(plans.budgets.overhead.toString, "1024")
    assertEquals(plans.budgets.run.tokens.toString, "400000")
    assertEquals(plans.budgets.dailyUsd.toString, "10")
    val keyed = read(claudeKey = "true", opencodeLogin = "false").fold(fail(_), identity)
    assertEquals(keyed.logins.claudeCode, PlanPool.Login.ApiKey)
    assertEquals(keyed.logins.opencode, PlanPool.Login.ApiKey)
