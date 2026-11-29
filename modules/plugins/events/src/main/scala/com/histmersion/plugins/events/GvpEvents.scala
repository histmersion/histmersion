package com.histmersion
package plugins.events

import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure

final case class GvpEvents(minYear: GvpEvents.MinYear, gvp: GvpSettings) derives ConfigReader

object GvpEvents:
  type MinYear = MinYear.T
  object MinYear extends Newtype[Long, Pure]
