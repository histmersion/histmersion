package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.LibraryWorkflows)
final case class AgentEnrichGuardsConfig(
    minPlacedShare: AgentEnrichGuardsConfig.MinPlacedShare,
    centuryGapYears: AgentEnrichGuardsConfig.CenturyGapYears,
    pointerPhrases: AgentEnrichGuardsConfig.PointerPhrases
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def phrases: List[AgentEnrichGuardsConfig.PointerPhrase] =
    Option(pointerPhrases).toList
      .flatMap(_.value.split(",").toList)
      .map(_.trim)
      .filter(_.nonEmpty)
      .distinct
      .map(_.toLowerCase(java.util.Locale.ROOT))
      .distinct
      .map(AgentEnrichGuardsConfig.PointerPhrase(_))

object AgentEnrichGuardsConfig:
  type PointerPhrase = PointerPhrase.T
  object PointerPhrase extends Newtype[String, Pure]

  type MinPlacedShare = MinPlacedShare.T
  object MinPlacedShare extends Newtype[Double, Pure]
  type CenturyGapYears = CenturyGapYears.T
  object CenturyGapYears extends Newtype[Int, Pure]
  type PointerPhrases = PointerPhrases.T
  object PointerPhrases extends Newtype[String, Pure]
