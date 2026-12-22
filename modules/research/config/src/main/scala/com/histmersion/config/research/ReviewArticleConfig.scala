package com.histmersion
package config.research

import domain.automation.models.{ModelStep, ToolLoop}
import domain.research.articles.review.Ledger
import domain.research.workflows.{ReviewArticle, ReviewPanel}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

import java.time.Duration

final case class ReviewArticleConfig(
    maxRounds: ReviewPanel.Count,
    roundsCap: ReviewPanel.Count,
    articleChars: ReviewPanel.Count,
    fixerMaxTokens: ToolLoop.MaxTokens,
    fixerTurnsPerFinding: ReviewPanel.Count,
    fixerTurnsCap: ReviewPanel.Count,
    recheckTurns: ReviewPanel.Count,
    spotChecks: ReviewPanel.Count,
    ledgerClosedLines: ReviewPanel.Count,
    finalPanel: ReviewPanel.Text,
    critiquePairs: ReviewPanel.Count,
    critiqueReasoned: ReviewPanel.Count,
    backlogChars: Ledger.Backlog.Chars
) derives ConfigReader:
  def settings(
      minRatio: ReviewPanel.MinRatio,
      reasonChars: ReviewPanel.Count,
      steps: ModelStep.Limits,
      limit: Duration
  ): ReviewArticle.Settings =
    ReviewArticle.Settings(
      maxRounds = maxRounds,
      roundsCap = roundsCap,
      articleChars = articleChars,
      fixerMaxTokens = fixerMaxTokens,
      fixerTurnsPerFinding = fixerTurnsPerFinding,
      fixerTurnsCap = fixerTurnsCap,
      recheckTurns = recheckTurns,
      spotChecks = spotChecks,
      ledgerClosedLines = ledgerClosedLines,
      finalPanel =
        if finalPanel == ReviewPanel.Text("always") then ReviewArticle.FinalPanel.Always
        else if finalPanel == ReviewPanel.Text("never") then ReviewArticle.FinalPanel.Never
        else ReviewArticle.FinalPanel.Clear,
      critiquePairs = critiquePairs,
      critiqueReasoned = critiqueReasoned,
      minRatio = minRatio,
      reasonChars = reasonChars,
      backlogChars = backlogChars,
      steps = steps,
      limit = limit
    )

object ReviewArticleConfig:
  def read(
      root: Config,
      steps: ModelStep.Limits,
      limit: Duration
  ): Either[ConfigDecodingError, ReviewArticle.Settings] =
    for
      review <- ConfigReader[ReviewArticleConfig].from(root.getValue("histmersion.agents.review"))
      minRatio <- ConfigReader[ReviewPanel.MinRatio].from(root.getValue("histmersion.agents.verify.quote-min-ratio"))
      reasonChars <- ConfigReader[ReviewPanel.Count].from(root.getValue("histmersion.limits.coverage-reason-chars"))
    yield review.settings(minRatio = minRatio, reasonChars = reasonChars, steps = steps, limit = limit)
