package com.histmersion
package config.automation

import domain.automation.goals.PlanGoal

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class GoalPlanningConfigSuite extends FunSuite:
  test("goal planning retains the four existing plan limits"):
    val root = ConfigFactory.parseString("""histmersion.agents.plan {
      max-sub-goals = 3
      max-queries = 5
      max-works = 8
      query-chars = 240
    }""")
    assertEquals(
      GoalPlanningConfig.caps(root),
      Right(
        PlanGoal.Caps(
          subGoals = PlanGoal.Limit(3),
          queries = PlanGoal.Limit(5),
          works = PlanGoal.Limit(8),
          queryChars = PlanGoal.Limit(240)
        )
      )
    )

  test("a malformed or missing plan limit is refused"):
    assert(GoalPlanningConfig.caps(ConfigFactory.parseString("histmersion.agents.plan.max-queries = wrong")).isLeft)
