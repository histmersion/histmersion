package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.ResearchWorkflows)
final case class AgentCompileConfig(
    maxSources: AgentCompileConfig.MaxSources,
    recordChars: AgentCompileConfig.RecordChars,
    maxClaims: AgentCompileConfig.MaxClaims,
    draftMaxTokens: AgentCompileConfig.DraftMaxTokens,
    review: AgentCompileConfig.Review
) derives ConfigReader

object AgentCompileConfig:
  type MaxSources = MaxSources.T
  object MaxSources extends Newtype[Int, Pure]
  type RecordChars = RecordChars.T
  object RecordChars extends Newtype[Int, Pure]
  type MaxClaims = MaxClaims.T
  object MaxClaims extends Newtype[Int, Pure]
  type DraftMaxTokens = DraftMaxTokens.T
  object DraftMaxTokens extends Newtype[Int, Pure]
  type Review = Review.T
  object Review extends Newtype[Boolean, Pure]
