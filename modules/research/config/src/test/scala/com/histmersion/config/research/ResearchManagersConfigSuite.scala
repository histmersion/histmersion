package com.histmersion
package config.research

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.managers.Manager
import domain.research.workflows.{ReviewManagerPolicy, SeedManagerKind}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ResearchManagersConfigSuite extends FunSuite:
  private val blocks =
    """histmersion.agents {
      |  managers.review { max-runs = 2, rounds = 3, max-runs-per-article = 3, no-progress-runs = 2, reopen-limit = 2,
      |    cooldown-minutes = 30, low-water = 2, refill-batch = 10, stale-after-days = 90, stale-scan-minutes = 60,
      |    infer-filter = true, extend-min-new = 0, extend-cooldown-days = 14 }
      |  managers.seed { max-runs = 1 }
      |  review { max-rounds = 3, rounds-cap = 5 }
      |  seed { max-articles = 6, min-sources = 5, max-overlap = 0.5, vocabulary = 40, overlap-sources = 1000 }
      |  approvals.auto { articles-per-goal-per-day = 6, max-goal-depth = 2 }
      |  autopilot { max-unfinished-goals = 10 }
      |}""".stripMargin

  test("the review and seed kinds read master's agents.managers.review, managers.seed, seed and approvals.auto keys"):
    val read =
      ResearchManagersConfig.read(ConfigFactory.parseString(blocks)).fold(problem => fail(problem.toString), identity)
    assertEquals(read.review.rounds, ReviewManagerPolicy.Count(3))
    assertEquals(read.review.roundsCap, ReviewManagerPolicy.Count(5))
    assertEquals(read.review.staleScanMinutes, ReviewManagerPolicy.Count(60))
    assertEquals(read.review.inferFilter, ReviewManagerPolicy.Switch(literal = true))
    assertEquals(read.seed.maxRuns, Manager.Config.Count(1))
    assertEquals(read.seed.minSources, Manager.Config.Count(5))
    assertEquals(read.seed.maxGoalDepth, SeedManagerKind.Depth(2))
    assertEquals(read.seed.maxUnfinishedGoals, AutopilotPolicy.Count(10))

  test("the review kind reads its round cap from agents.review.rounds-cap"):
    assert(ResearchManagersConfig.read(ConfigFactory.parseString(blocks.replace("rounds-cap = 5", ""))).isLeft)

  test("a missing review key is refused"):
    assert(
      ResearchManagersConfig
        .read(ConfigFactory.parseString(blocks.replace("rounds = 3,", "")))
        .isLeft
    )
