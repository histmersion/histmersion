package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.ResearchWorkflows)
final case class AgentReviewConfig(
    maxRounds: AgentReviewConfig.MaxRounds,
    roundsCap: AgentReviewConfig.RoundsCap,
    articleChars: AgentReviewConfig.ArticleChars,
    fixerMaxTokens: AgentReviewConfig.FixerMaxTokens,
    fixerTurnsPerFinding: AgentReviewConfig.FixerTurnsPerFinding,
    fixerTurnsCap: AgentReviewConfig.FixerTurnsCap,
    recheckTurns: AgentReviewConfig.RecheckTurns,
    ledgerClosedLines: AgentReviewConfig.LedgerClosedLines,
    finalPanel: AgentReviewConfig.FinalPanel,
    spotChecks: AgentReviewConfig.SpotChecks,
    critiquePairs: AgentReviewConfig.CritiquePairs,
    critiqueReasoned: AgentReviewConfig.CritiqueReasoned
) derives ConfigReader:
  def finalPanelMode: FinalPanel = FinalPanel.parse(finalPanel).getOrElse(FinalPanel.Clear)

object AgentReviewConfig:
  type MaxRounds = MaxRounds.T
  object MaxRounds extends Newtype[Int, Pure]
  type RoundsCap = RoundsCap.T
  object RoundsCap extends Newtype[Int, Pure]
  type ArticleChars = ArticleChars.T
  object ArticleChars extends Newtype[Int, Pure]
  type FixerMaxTokens = FixerMaxTokens.T
  object FixerMaxTokens extends Newtype[Int, Pure]
  type FixerTurnsPerFinding = FixerTurnsPerFinding.T
  object FixerTurnsPerFinding extends Newtype[Int, Pure]
  type FixerTurnsCap = FixerTurnsCap.T
  object FixerTurnsCap extends Newtype[Int, Pure]
  type RecheckTurns = RecheckTurns.T
  object RecheckTurns extends Newtype[Int, Pure]
  type LedgerClosedLines = LedgerClosedLines.T
  object LedgerClosedLines extends Newtype[Int, Pure]
  type FinalPanel = FinalPanel.T
  object FinalPanel extends Newtype[String, Pure]
  type SpotChecks = SpotChecks.T
  object SpotChecks extends Newtype[Int, Pure]
  type CritiquePairs = CritiquePairs.T
  object CritiquePairs extends Newtype[Int, Pure]
  type CritiqueReasoned = CritiqueReasoned.T
  object CritiqueReasoned extends Newtype[Int, Pure]
