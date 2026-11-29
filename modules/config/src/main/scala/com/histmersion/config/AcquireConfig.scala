package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.LibraryAcquisition)
final case class AcquireConfig(
    contactEmail: AcquireConfig.ContactEmail,
    openalex: ServiceConfig,
    crossref: ServiceConfig,
    unpaywall: ServiceConfig,
    core: CoreServiceConfig,
    semanticScholar: KeyedServiceConfig,
    europepmc: ServiceConfig,
    pmcDataset: ServiceConfig,
    publicUserAgent: AcquireConfig.PublicUserAgent,
    zenodo: ServiceConfig,
    datacite: ServiceConfig,
    doiHandles: ServiceConfig,
    landing: LandingConfig,
    arxiv: ServiceConfig,
    archiveOrg: ServiceConfig,
    wikipedia: ServiceConfig,
    retractionWatch: RetractionWatchConfig,
    chain: CommaList,
    allowUnauthorised: AcquireConfig.AllowUnauthorised,
    agentsMayUseUnauthorised: AcquireConfig.AgentsMayUseUnauthorised,
    userAgent: AcquireConfig.UserAgent,
    timeoutSeconds: AcquireConfig.TimeoutSeconds,
    spoolDir: AcquireConfig.SpoolDir,
    defaults: AcquireDefaults,
    tls: TlsConfig,
    candidates: CandidatesConfig,
    recheck: RecheckConfig
) derives ConfigReader:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def contact: Option[AcquireConfig.ContactEmail] =
    Option(contactEmail).map(_.value.trim).filter(_.nonEmpty).map(AcquireConfig.ContactEmail(_))

  def mailto: AcquireConfig.ContactEmail = contact.getOrElse(AcquireConfig.ContactEmail(""))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def chainIds: List[AcquireConfig.ChainId] = chain.entries.map(e => AcquireConfig.ChainId(e.value))

object AcquireConfig:
  type ChainId = ChainId.T
  object ChainId extends Newtype[String, Pure]

  type ContactEmail = ContactEmail.T
  object ContactEmail extends Newtype[String, Pure]
  type PublicUserAgent = PublicUserAgent.T
  object PublicUserAgent extends Newtype[String, Pure]
  type AllowUnauthorised = AllowUnauthorised.T
  object AllowUnauthorised extends Newtype[Boolean, Pure]

  type AgentsMayUseUnauthorised = AgentsMayUseUnauthorised.T
  object AgentsMayUseUnauthorised extends Newtype[Boolean, Pure]
  type UserAgent = UserAgent.T
  object UserAgent extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type SpoolDir = SpoolDir.T
  object SpoolDir extends Newtype[String, Pure]
