package com.histmersion
package config.automation

import domain.automation.agents.Scratch
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

final case class AgentStateConfig(numberDigits: AgentStateConfig.Digits, maxBytes: AgentStateConfig.Bytes)
    derives ConfigReader:
  def limits: Scratch.Limits =
    Scratch.Limits(digits = Scratch.Digits.lift.carried(numberDigits), bytes = Scratch.Bytes.lift.carried(maxBytes))

object AgentStateConfig:
  type Digits = Digits.T
  object Digits extends Newtype[Int, GreaterEqual[1] & LessEqual[16383]]

  type Bytes = Bytes.T
  object Bytes extends Newtype[Int, GreaterEqual[1] & LessEqual[2147483647]]

  final case class Agents(state: AgentStateConfig) derives ConfigReader

  final case class Block(agents: Agents) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Scratch.Limits] =
    ConfigReader[Root].from(root.root).map(_.histmersion.agents.state.limits)
