package com.histmersion
package plugins.events

import hearth.kindlings.sconfigderivation.ConfigReader

final case class GvpConfig(events: GvpEvents) derives ConfigReader
