package com.histmersion
package domain.library.acquisition
import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.upstreams.landing.{InvenioRecord, RepositoryLanding}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class LandingSettings(
    enabled: LandingSettings.Enabled,
    maxPages: LandingSettings.MaxPages,
    allowHosts: LandingSettings.AllowHosts,
    denyHosts: LandingSettings.DenyHosts,
    denyHostsExtra: LandingSettings.DenyHostsExtra,
    academicHostWords: LandingSettings.AcademicHostWords,
    generators: LandingSettings.Generators,
    denyGenerators: LandingSettings.DenyGenerators,
    denyHostWords: LandingSettings.DenyHostWords,
    oaPublisherHosts: LandingSettings.OaPublisherHosts,
    invenioRepositories: LandingSettings.InvenioRepositories = LandingSettings.InvenioRepositories("")
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def rules: RepositoryLanding.Rules =
    RepositoryLanding.Rules(
      LandingSettings.entries(allowHosts.value).map(RepositoryLanding.HostPattern(_)),
      (LandingSettings.entries(denyHosts.value).map(RepositoryLanding.HostPattern(_)) ++ LandingSettings
        .entries(denyHostsExtra.value)
        .map(RepositoryLanding.HostPattern(_))).distinct,
      LandingSettings.entries(academicHostWords.value).map(RepositoryLanding.HostWord(_)),
      LandingSettings.entries(generators.value).map(RepositoryLanding.Rules.Generators(_)),
      LandingSettings.entries(denyGenerators.value).map(RepositoryLanding.Rules.DenyGenerators(_)),
      LandingSettings.entries(denyHostWords.value).map(RepositoryLanding.HostWord(_)),
      LandingSettings.entries(oaPublisherHosts.value).map(RepositoryLanding.HostPattern(_))
    )

object LandingSettings:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type MaxPages = MaxPages.T
  object MaxPages extends Newtype[Int, Pure]
  type AllowHosts = AllowHosts.T
  object AllowHosts extends Newtype[String, Pure]
  type DenyHosts = DenyHosts.T
  object DenyHosts extends Newtype[String, Pure]
  type DenyHostsExtra = DenyHostsExtra.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object DenyHostsExtra extends Newtype[String, Pure]
  type AcademicHostWords = AcademicHostWords.T
  object AcademicHostWords extends Newtype[String, Pure]
  type Generators = Generators.T
  object Generators extends Newtype[String, Pure]
  type DenyGenerators = DenyGenerators.T
  object DenyGenerators extends Newtype[String, Pure]
  type DenyHostWords = DenyHostWords.T
  object DenyHostWords extends Newtype[String, Pure]
  type OaPublisherHosts = OaPublisherHosts.T
  object OaPublisherHosts extends Newtype[String, Pure]
  type InvenioRepositories = InvenioRepositories.T
  object InvenioRepositories extends Newtype[String, Pure]:
    extension (listed: InvenioRepositories)
      def repositories: List[InvenioRecord.Repository] =
        listed.value
          .split(",")
          .toList
          .flatMap(_.split("=", 2).toList.map(_.trim.toLowerCase(java.util.Locale.ROOT)) match
            case host :: prefix :: Nil if host.nonEmpty && prefix.nonEmpty =>
              List(
                InvenioRecord.Repository(
                  InvenioRecord.Repository.Host(s"$host"),
                  InvenioRecord.Repository.DoiPrefix(s"$prefix")
                )
              )
            case _ => Nil)

  private def entries(list: String): List[String] =
    Option(list).getOrElse("").split(",").toList.map(_.trim.toLowerCase(java.util.Locale.ROOT)).filter(_.nonEmpty)
