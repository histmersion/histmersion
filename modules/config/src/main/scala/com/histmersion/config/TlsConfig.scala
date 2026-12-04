package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Config)
final case class TlsConfig(
    systemTrust: TlsConfig.SystemTrust,
    extraCaFile: TlsConfig.ExtraCaFile,
    fetchMissingIntermediates: TlsConfig.FetchMissingIntermediates
) derives ConfigReader:
  @tolerated(LintRule.Global, "pending G15 (no globals; everything from config)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def extraCa: Option[TlsConfig.ExtraCaFile] =
    Option(extraCaFile)
      .map(_.value.trim)
      .filter(_.nonEmpty)
      .map(p => if p.startsWith("~") then System.getProperty("user.home") + p.drop(1) else p)
      .map(TlsConfig.ExtraCaFile(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def custom: Boolean = systemTrust.value || extraCa.isDefined || fetchMissingIntermediates.value

object TlsConfig:
  type FetchMissingIntermediates = FetchMissingIntermediates.T
  object FetchMissingIntermediates extends Newtype[Boolean, Pure]

  type SystemTrust = SystemTrust.T
  object SystemTrust extends Newtype[Boolean, Pure]
  type ExtraCaFile = ExtraCaFile.T
  object ExtraCaFile extends Newtype[String, Pure]
