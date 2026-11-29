package com.histmersion
package plugins.events

import hearth.kindlings.sconfigderivation.ConfigReader

final case class NoaaConfig(events: NoaaEvents) derives ConfigReader
