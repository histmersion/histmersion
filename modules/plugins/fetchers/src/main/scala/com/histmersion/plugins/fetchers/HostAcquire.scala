package com.histmersion
package plugins.fetchers

import com.histmersion.upstreams.settings.UpstreamSettings
import hearth.kindlings.sconfigderivation.ConfigReader

final case class HostAcquire(acquire: UpstreamSettings) derives ConfigReader
