package com.histmersion
package plugins.fetchers

import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader

final case class UnpaywallPeer(contactEmail: Option[UnpaywallConfig.ContactEmail] = None) derives ConfigReader
