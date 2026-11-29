package com.histmersion
package plugins.fetchers

import com.histmersion.plugin.Plugin.Config.given
import com.histmersion.upstreams.settings.UpstreamSettings
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class UnpaywallConfig(contactEmail: Option[UnpaywallConfig.ContactEmail], acquire: UpstreamSettings)
    derives ConfigReader:
  def email: Option[UnpaywallConfig.ContactEmail] =
    UnpaywallConfig.own(contactEmail).orElse(acquire.contact.map(c => UnpaywallConfig.ContactEmail.ofUpstream(c)))

object UnpaywallConfig:

  type ContactEmail = ContactEmail.T
  object ContactEmail extends Newtype[String, Pure]:
    def ofUpstream(contact: UpstreamSettings.ContactEmail): ContactEmail = ContactEmail(s"$contact")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def own(contact: Option[ContactEmail]): Option[ContactEmail] =
    contact.map(c => ContactEmail(c.value.trim)).filter(_.value.nonEmpty)
