package com.histmersion
package upstreams.settings
import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.domain.library.acquisition.{CoreEndpoint, Endpoint, LandingSettings, SearchDefaults}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class UpstreamSettings(
    contactEmail: UpstreamSettings.ContactEmail,
    openalex: Endpoint,
    crossref: Endpoint,
    unpaywall: Endpoint,
    core: CoreEndpoint,
    europepmc: Endpoint,
    pmcDataset: Endpoint,
    publicUserAgent: UpstreamSettings.PublicUserAgent,
    zenodo: Endpoint,
    datacite: Endpoint,
    doiHandles: Endpoint,
    landing: LandingSettings,
    arxiv: Endpoint,
    archiveOrg: Endpoint,
    defaults: SearchDefaults
) derives ConfigReader:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def contact: Option[UpstreamSettings.ContactEmail] = (Option(contactEmail)
    .map((_).value.trim)
    .filter(_.nonEmpty))
    .map(refactorValue => UpstreamSettings.ContactEmail(refactorValue))

  def mailto: UpstreamSettings.ContactEmail = contact.getOrElse(UpstreamSettings.ContactEmail(""))

object UpstreamSettings:

  type ContactEmail = ContactEmail.T
  object ContactEmail extends Newtype[String, Pure]
  type PublicUserAgent = PublicUserAgent.T
  object PublicUserAgent extends Newtype[String, Pure]
