package com.histmersion
package plugins.fetchers

import com.histmersion.plugin.Secret
import com.histmersion.upstreams.settings.UpstreamSettings
import hearth.kindlings.sconfigderivation.ConfigReader

final case class CoreConfig(apiKey: Option[Secret], acquire: UpstreamSettings) derives ConfigReader
