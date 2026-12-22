package com.histmersion
package config.research

import domain.automation.models.ModelStep
import domain.research.workflows.{ArticlePlanning, ProposeArticles}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

import java.time.Duration

final case class ProposeArticlesConfig(
    maxArticles: ArticlePlanning.Count,
    minSources: ArticlePlanning.Count,
    maxOverlap: ArticlePlanning.Share,
    vocabulary: ArticlePlanning.Count,
    overlapSources: ArticlePlanning.Count
) derives ConfigReader:
  def settings(steps: ModelStep.Limits, limit: Duration): ProposeArticles.Settings =
    ProposeArticles.Settings(
      maxArticles = maxArticles,
      minSources = minSources,
      maxOverlap = maxOverlap,
      vocabulary = vocabulary,
      overlapSources = overlapSources,
      steps = steps,
      limit = limit
    )

object ProposeArticlesConfig:
  def read(
      root: Config,
      steps: ModelStep.Limits,
      limit: Duration
  ): Either[ConfigDecodingError, ProposeArticles.Settings] =
    ConfigReader[ProposeArticlesConfig].from(root.getValue("histmersion.agents.seed")).map(_.settings(steps, limit))
