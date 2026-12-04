package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.LibraryAcquisition)
final case class LandingConfig(
    enabled: LandingConfig.Enabled,
    maxPages: ItemCount,
    allowHosts: CommaList,
    denyHosts: CommaList,
    denyHostsExtra: CommaList,
    academicHostWords: CommaList,
    generators: CommaList,
    denyGenerators: CommaList,
    denyHostWords: CommaList,
    oaPublisherHosts: CommaList,
    browserDownloadHosts: CommaList = CommaList(""),
    invenioRepositories: CommaList = CommaList("")
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def refusingHosts: List[LandingConfig.RefusingHost] =
    browserDownloadHosts.entries.map(e => LandingConfig.RefusingHost(e.value))

object LandingConfig:
  type RefusingHost = RefusingHost.T
  object RefusingHost extends Newtype[String, Pure]

  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
