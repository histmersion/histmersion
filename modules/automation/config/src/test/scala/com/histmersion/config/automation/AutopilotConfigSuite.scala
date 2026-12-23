package com.histmersion
package config.automation

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.managers.Cron

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class AutopilotConfigSuite extends FunSuite:
  private val block =
    """histmersion.agents.autopilot {
      |  ensure-minutes = 5, watch-ingest-per-day = 5, watch-cron = "@weekly", seed-cron = "@weekly",
      |  finished-watch-cron = "@monthly", extend-min-new = 3, backup-hours = 24, lint-hours = 24,
      |  next-article-hours = 24, max-unfinished-goals = 10
      |}""".stripMargin

  test("the autopilot's upkeep reads master's ensure, cron, ingest, extend and next-article keys"):
    val read =
      AutopilotConfig.upkeep(ConfigFactory.parseString(block)).fold(problem => fail(problem.toString), identity)
    assertEquals(read.ensureMinutes, AutopilotPolicy.Minutes(5))
    assertEquals(read.policy.watchCron, Cron.Text("@weekly"))
    assertEquals(read.policy.finishedWatchCron, Cron.Text("@monthly"))
    assertEquals(read.policy.watchIngestPerDay, AutopilotPolicy.Count(5))
    assertEquals(read.policy.extendMinNew, AutopilotPolicy.Count(3))
    assertEquals(read.nextArticleHours, AutopilotPolicy.Hours(24))

  test("a missing upkeep key is refused"):
    assert(AutopilotConfig.upkeep(ConfigFactory.parseString(block.replace("seed-cron = \"@weekly\",", ""))).isLeft)
