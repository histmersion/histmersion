package com.histmersion
package plugins.events

import hearth.kindlings.sconfigderivation.ConfigReader

final case class NoaaEvents(noaa: NoaaSettings) derives ConfigReader
