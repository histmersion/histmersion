package com.histmersion
package plugins.media

import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure

final case class DepictsSettings(
    perEvent: DepictsSettings.PerEvent,
    searchLimit: DepictsSettings.SearchLimit,
    depictedBy: DepictsSettings.DepictedBy
) derives ConfigReader

object DepictsSettings:
  type PerEvent = PerEvent.T
  object PerEvent extends Newtype[Int, Pure]
  type SearchLimit = SearchLimit.T
  object SearchLimit extends Newtype[Int, Pure]
  type DepictedBy = DepictedBy.T
  object DepictedBy extends Newtype[Boolean, Pure]
