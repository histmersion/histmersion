package com.histmersion
package config.research

import domain.automation.models.ModelStep
import domain.research.workflows.{FilterInference, InferFilter}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

import java.time.Duration

final case class InferFilterConfig(
    minHits: FilterInference.Count,
    maxHits: FilterInference.Count,
    minCitedShare: FilterInference.Share,
    sample: FilterInference.Count,
    citedShown: FilterInference.Count,
    excerptChars: FilterInference.Count
) derives ConfigReader:
  def limits: FilterInference.Limits =
    FilterInference.Limits.bounded(minHits = minHits, maxHits = maxHits, minCitedShare = minCitedShare)
  def settings(steps: ModelStep.Limits, limit: Duration): InferFilter.Settings =
    InferFilter.Settings(
      limits = limits,
      sample = sample,
      shown = citedShown,
      excerpt = excerptChars,
      steps = steps,
      limit = limit
    )

object InferFilterConfig:
  def read(root: Config): Either[ConfigDecodingError, InferFilterConfig] =
    ConfigReader[InferFilterConfig].from(root.getValue("histmersion.agents.infer-filter"))
