package com.histmersion
package config.automation

import domain.automation.models.{ModelStep, ToolLoop}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class StepConfig(
    maxIterations: ToolLoop.Iteration,
    maxTokens: ToolLoop.MaxTokens,
    maxRetries: ModelStep.Retries,
    probeAnswerChars: ModelStep.Chars,
    previousAnswerChars: ModelStep.Chars,
    retryPoints: ModelStep.Points
) derives ConfigReader

object StepConfig:
  final case class Agents(step: StepConfig) derives ConfigReader
  final case class Block(agents: Agents) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def limits(root: Config): Either[ConfigDecodingError, ModelStep.Limits] =
    ConfigReader[Root]
      .from(root.root)
      .map(read =>
        val step = read.histmersion.agents.step
        ModelStep.Limits(
          step.maxIterations,
          step.maxTokens,
          step.maxRetries,
          step.probeAnswerChars,
          ModelStep.Retry(step.previousAnswerChars, step.retryPoints)
        )
      )
