package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Media)
final case class MediaDepictsConfig(
    perEvent: MediaDepictsConfig.PerEvent,
    searchLimit: MediaDepictsConfig.SearchLimit,
    depictedBy: MediaDepictsConfig.DepictedBy,
    licences: MediaDepictsConfig.Licences
) derives ConfigReader

object MediaDepictsConfig:
  type PerEvent = PerEvent.T
  object PerEvent extends Newtype[Int, Pure]
  type SearchLimit = SearchLimit.T
  object SearchLimit extends Newtype[Int, Pure]
  type DepictedBy = DepictedBy.T
  object DepictedBy extends Newtype[Boolean, Pure]
  type Licences = Licences.T
  object Licences extends Newtype[String, Pure]
