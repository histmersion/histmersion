package com.histmersion
package config.automation

import domain.automation.agents.ToolResultCap
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

final case class ToolResultCapConfig(
    resultMaxChars: ToolResultCapConfig.Chars,
    bodyChars: ToolResultCapConfig.Chars,
    queryMaxRows: ToolResultCapConfig.Rows
) derives ConfigReader:
  def caps: ToolResultCap =
    ToolResultCap(
      resultMaxChars = ToolResultCap.Chars.lift.carried(resultMaxChars),
      bodyChars = ToolResultCap.Chars.lift.carried(bodyChars),
      queryMaxRows = ToolResultCap.Rows.lift.carried(queryMaxRows)
    )

object ToolResultCapConfig:
  type Chars = Chars.T
  object Chars extends Newtype[Int, GreaterEqual[0] & LessEqual[2147483647]]

  type Rows = Rows.T
  object Rows extends Newtype[Int, GreaterEqual[0] & LessEqual[2147483647]]

  final case class Agents(tools: ToolResultCapConfig) derives ConfigReader

  final case class Block(agents: Agents) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, ToolResultCap] =
    ConfigReader[Root].from(root.root).map(_.histmersion.agents.tools.caps)
