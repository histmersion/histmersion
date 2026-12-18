package com.histmersion
package config.automation

import domain.automation.agents.RunToken
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

import java.time.Duration

final case class RunTokenConfig(graceSeconds: RunTokenConfig.Seconds) derives ConfigReader:
  def grace: RunToken.Grace = RunToken.Grace.lift.carried(RunTokenConfig.Seconds.span(graceSeconds))

object RunTokenConfig:
  type Seconds = Seconds.T
  object Seconds extends Newtype[Int, GreaterEqual[1] & LessEqual[3600]]:
    private[RunTokenConfig] def span(seconds: Seconds): Span = Span.of(Duration.ofSeconds(unwrap(seconds).toLong))

  type Span = Span.T
  object Span extends Newtype[Duration, Pure]:
    private[RunTokenConfig] def of(duration: Duration): Span = carry(duration)

  final case class Agents(runTokens: RunTokenConfig) derives ConfigReader

  final case class Block(agents: Agents) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, RunToken.Grace] =
    ConfigReader[Root].from(root.root).map(_.histmersion.agents.runTokens.grace)
