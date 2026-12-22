package com.histmersion
package config.research

import domain.automation.models.{ModelStep, ToolLoop}
import domain.research.workflows.{CompileArticle, CompileEvidence, ReviewPanel}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

import java.time.Duration

final case class CompileArticleConfig(
    maxSources: CompileEvidence.Count,
    recordChars: CompileEvidence.Count,
    maxClaims: CompileEvidence.Count,
    draftMaxTokens: ToolLoop.MaxTokens,
    review: Boolean
) derives ConfigReader:
  def settings(
      minRatio: ReviewPanel.MinRatio,
      reasonChars: ReviewPanel.Count,
      steps: ModelStep.Limits,
      limit: Duration
  ): CompileArticle.Settings =
    CompileArticle.Settings(
      maxSources = maxSources,
      recordChars = recordChars,
      maxClaims = maxClaims,
      draftMaxTokens = draftMaxTokens,
      review = if review then CompileArticle.Review.Chained else CompileArticle.Review.Unchained,
      minRatio = minRatio,
      reasonChars = reasonChars,
      steps = steps,
      limit = limit
    )

object CompileArticleConfig:
  def read(
      root: Config,
      steps: ModelStep.Limits,
      limit: Duration
  ): Either[ConfigDecodingError, CompileArticle.Settings] =
    for
      compile <- ConfigReader[CompileArticleConfig].from(root.getValue("histmersion.agents.compile"))
      minRatio <- ConfigReader[ReviewPanel.MinRatio].from(root.getValue("histmersion.agents.verify.quote-min-ratio"))
      reasonChars <- ConfigReader[ReviewPanel.Count].from(root.getValue("histmersion.limits.coverage-reason-chars"))
    yield compile.settings(minRatio = minRatio, reasonChars = reasonChars, steps = steps, limit = limit)
