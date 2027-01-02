package com.histmersion
package config.automation

import domain.automation.goals.GoalBoard
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class GoalBoardConfig(recentDays: GoalBoard.Days, depthShown: GoalBoard.Depth) derives ConfigReader

object GoalBoardConfig:
  final case class Ui(goalsBoard: GoalBoardConfig) derives ConfigReader
  final case class RootUi(ui: Ui) derives ConfigReader
  final case class Root(histmersion: RootUi) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, GoalBoard.Settings] =
    ConfigReader[Root].from(root.root).map { found =>
      val board = found.histmersion.ui.goalsBoard
      GoalBoard.Settings(recentDays = board.recentDays, depthShown = board.depthShown)
    }
