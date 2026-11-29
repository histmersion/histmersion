package com.histmersion
package plugins.fetchers

import com.histmersion.upstreams.settings.UpstreamSettings
import hearth.kindlings.sconfigderivation.ConfigReader

/** `oa-landing`'s settings: the host's `histmersion.acquire` (its landing-page rules among them), and the contact
  * `oa-unpaywall` asks Unpaywall with — the landing step reads Unpaywall's record with the very same contact, so the
  * two share ONE request per work.
  */
final case class LandingConfig(acquire: UpstreamSettings, plugins: LandingPeers = LandingPeers()) derives ConfigReader:
  /** The contact Unpaywall is asked with on `oa-unpaywall`'s behalf: its own, else Histmersion's. */
  def unpaywallEmail: Option[UnpaywallConfig.ContactEmail] =
    UnpaywallConfig
      .own(plugins.oaUnpaywall.contactEmail)
      .orElse(acquire.contact.map(c => UnpaywallConfig.ContactEmail.ofUpstream(c)))
