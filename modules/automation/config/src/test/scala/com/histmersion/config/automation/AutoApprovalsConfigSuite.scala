package com.histmersion
package config.automation

import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy}

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class AutoApprovalsConfigSuite extends FunSuite:
  private def read(
      plan: String,
      publish: String,
      share: String
  ): Either[ConfigDecodingError, AutoApprovalsConfig.Settings] =
    AutoApprovalsConfig.settings(
      ConfigFactory.parseString(
        s"""histmersion { agents {
           |  approvals { article-plan = "$plan", goal-plan = manual, article-publish = "$publish",
           |    auto { articles-per-goal-per-day = 6, publish-per-day = 10, goal-plans-per-day = 5,
           |      publish-min-sources = 3, max-goal-depth = 2, goal-plans-backlog-share = $share,
           |      goal-plans-ceiling = 50, publish-backlog-share = 0, publish-ceiling = 40, per-tick = 25 } }
           |  autopilot { max-unfinished-goals = 10, max-open-sub-goals = 5, digest-hour = 7 }
           |  seed { min-sources = 4 } } }""".stripMargin
      )
    )

  private def settled(found: Either[ConfigDecodingError, AutoApprovalsConfig.Settings]): AutoApprovalsConfig.Settings =
    found.fold(refused => fail(refused.getMessage), identity)

  test("the kinds' modes: auto and checked decide by code, manual and anything else leave it to a person"):
    val auto = settled(read(plan = "auto", publish = "checked", share = "0"))
    assertEquals(auto.rules.plan.mode, AutoDecisions.Mode.Automatic)
    assertEquals(auto.rules.publish.mode, AutoDecisions.Mode.Automatic)
    assertEquals(auto.rules.goal.mode, AutoDecisions.Mode.Manual)
    val typo = settled(read(plan = "sometimes", publish = "manual", share = "0"))
    assertEquals(
      (typo.rules.plan.mode, typo.rules.publish.mode),
      (AutoDecisions.Mode.Manual, AutoDecisions.Mode.Manual)
    )

  test("a backlog share becomes per mille, and the scaled cap is master's: 0.34 of 64 open goal plans is 22"):
    val settings = settled(read(plan = "manual", publish = "manual", share = "0.34"))
    assertEquals(settings.rules.goal.share, AutoDecisions.Share(340))
    assertEquals(settings.rules.goal.cap(AutoDecisions.Count(64)), AutoDecisions.Count(22))
    assertEquals(settings.rules.goal.cap(AutoDecisions.Count(1000)), AutoDecisions.Count(50))
    assertEquals(settings.rules.publish.cap(AutoDecisions.Count(1000)), AutoDecisions.Count(10))

  test("the floors, depth, window and gates are read where master kept them"):
    val settings = settled(read(plan = "manual", publish = "manual", share = "0"))
    assertEquals(settings.planLeast, AutopilotPolicy.Count(4))
    assertEquals(settings.publishLeast, AutopilotPolicy.Count(3))
    assertEquals(settings.rules.deepest, AutopilotPolicy.Count(2))
    assertEquals(settings.rules.most, AutopilotPolicy.Count(25))
    assertEquals(settings.rules.unfinished, AutopilotPolicy.Count(10))
    assertEquals(settings.rules.openSubGoals, AutopilotPolicy.Count(5))
    assertEquals(settings.digestHour, AutopilotPolicy.Hour(7))
    assertEquals(settings.rules.plan.ceiling, settings.rules.plan.perDay)
