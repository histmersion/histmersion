package com.histmersion
package config.library

import domain.automation.models.ModelStep
import domain.catalogue.gazetteer.Geocode
import domain.library.sources.Body
import domain.library.workflows.{Enrichment, EnrichmentCheck, EnrichSource}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

import java.time.Duration

final case class EnrichmentConfig(
    windowChars: Enrichment.Window.Chars,
    maxWindows: Enrichment.Window.Count,
    headChars: Body.Length,
    upstream: Boolean,
    guards: EnrichmentConfig.Guards
) derives ConfigReader:
  def settings(verify: EnrichmentConfig.Verify, steps: ModelStep.Limits, limit: Duration): EnrichSource.Settings =
    EnrichSource.Settings(
      headChars,
      windowChars,
      maxWindows,
      verify.quoteMinRatio,
      verify.maxAbsYear,
      EnrichmentCheck
        .Guards(guards.minPlacedShare, guards.centuryGapYears, EnrichmentConfig.Phrases.split(guards.pointerPhrases)),
      steps,
      limit,
      if upstream then EnrichSource.Network.Enabled else EnrichSource.Network.Disabled
    )

object EnrichmentConfig:
  def placeholder(root: Config): Either[ConfigDecodingError, Geocode.PlaceholderMin] =
    ConfigReader[Geocode.PlaceholderMin].from(root.getValue("histmersion.places.geocode-placeholder-min"))

  type Phrases = Phrases.T
  object Phrases extends Newtype[String, Pure]:
    private[EnrichmentConfig] def split(value: Phrases): Vector[EnrichmentCheck.Text] =
      unwrap(value)
        .split(',')
        .toVector
        .map(_.trim)
        .filter(_.nonEmpty)
        .distinct
        .map(text => EnrichmentCheck.Text.lift.carried(carry(text)))

  final case class Guards(
      minPlacedShare: EnrichmentCheck.Share,
      centuryGapYears: EnrichmentCheck.Gap,
      pointerPhrases: Phrases
  ) derives ConfigReader
  final case class Verify(quoteMinRatio: Enrichment.Minimum, maxAbsYear: EnrichmentCheck.MaximumYear)
      derives ConfigReader

  def settings(
      root: Config,
      steps: ModelStep.Limits,
      limit: Duration
  ): Either[ConfigDecodingError, EnrichSource.Settings] =
    for
      enrich <- ConfigReader[EnrichmentConfig].from(root.getValue("histmersion.agents.enrich"))
      verify <- ConfigReader[Verify].from(root.getValue("histmersion.agents.verify"))
    yield enrich.settings(verify, steps, limit)
