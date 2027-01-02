package com.histmersion
package config.automation

import domain.automation.goals.GoalBoard

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class GoalBoardConfigSuite extends FunSuite:
  test("histmersion.ui.goals-board reads the window of new articles and the levels shown open"):
    assertEquals(
      GoalBoardConfig.settings(
        ConfigFactory.parseString("histmersion { ui { goals-board { recent-days = 7, depth-shown = 3 } } }")
      ),
      Right(GoalBoard.Settings(recentDays = GoalBoard.Days(7), depthShown = GoalBoard.Depth(3)))
    )

  test("a board without its settings is refused under its key"):
    GoalBoardConfig.settings(ConfigFactory.parseString("histmersion { ui { } }")) match
      case Left(refused) => assert(refused.getMessage.contains("goals-board"), refused.getMessage)
      case Right(read)   => fail(read.toString)
