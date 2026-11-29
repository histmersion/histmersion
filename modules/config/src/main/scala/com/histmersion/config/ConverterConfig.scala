package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.LibraryIngest)
final case class ConverterConfig(
    url: ConverterConfig.Url,
    timeoutSeconds: ConverterConfig.TimeoutSeconds,
    parallelism: ConverterConfig.Parallelism,
    dpi: ConverterConfig.Dpi,
    maxImagePx: ConverterConfig.MaxImagePx,
    spoolDir: ConverterConfig.SpoolDir,
    healthTimeoutMs: ConverterConfig.HealthTimeoutMs,
    healthCacheMs: ConverterConfig.HealthCacheMs,
    secondsPerPage: ConverterConfig.SecondsPerPage,
    secondsPerPageQuality: ConverterConfig.SecondsPerPageQuality,
    secondsPerScannedPage: ConverterConfig.SecondsPerScannedPage
) derives ConfigReader

object ConverterConfig:
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type Parallelism = Parallelism.T
  object Parallelism extends Newtype[Int, Pure]
  type Dpi = Dpi.T
  object Dpi extends Newtype[Int, Pure]
  type MaxImagePx = MaxImagePx.T
  object MaxImagePx extends Newtype[Int, Pure]
  type SpoolDir = SpoolDir.T
  object SpoolDir extends Newtype[String, Pure]
  type HealthTimeoutMs = HealthTimeoutMs.T
  object HealthTimeoutMs extends Newtype[Int, Pure]
  type HealthCacheMs = HealthCacheMs.T
  object HealthCacheMs extends Newtype[Int, Pure]
  type SecondsPerPage = SecondsPerPage.T
  @tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
  object SecondsPerPage extends Newtype[Int, Pure]
  type SecondsPerPageQuality = SecondsPerPageQuality.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object SecondsPerPageQuality extends Newtype[Int, Pure]
  type SecondsPerScannedPage = SecondsPerScannedPage.T
  @tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
  object SecondsPerScannedPage extends Newtype[Int, Pure]
