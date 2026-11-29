package com.histmersion
package plugins.fetchers

import com.histmersion.upstreams.settings.UpstreamSettings
import hearth.kindlings.sconfigderivation.ConfigReader

final case class LandingConfig(acquire: UpstreamSettings, plugins: LandingPeers = LandingPeers()) derives ConfigReader:
  def unpaywallEmail: Option[UnpaywallConfig.ContactEmail] =
    UnpaywallConfig
      .own(plugins.oaUnpaywall.contactEmail)
      .orElse(acquire.contact.map(c => UnpaywallConfig.ContactEmail.ofUpstream(c)))
