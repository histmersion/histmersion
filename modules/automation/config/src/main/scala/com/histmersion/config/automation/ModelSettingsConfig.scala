package com.histmersion
package config.automation

import domain.automation.agents.AgentRole
import domain.automation.models.{Allowance, Chain, ModelSettings, Price}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class ModelSettingsConfig(
    roles: ModelSettingsConfig.Roles,
    prices: Price.Spec,
    allowances: Allowance.Spec,
    quota: ModelSettingsConfig.Quota
) derives ConfigReader

object ModelSettingsConfig:
  final case class Roles(
      probe: Chain.Spec,
      extractor: Chain.Spec,
      reviewer: Chain.Spec,
      coldReader: Chain.Spec,
      skeptic: Chain.Spec,
      fixer: Chain.Spec,
      planner: Chain.Spec,
      writer: Chain.Spec
  ) derives ConfigReader:
    def of(role: AgentRole): Chain.Spec = role match
      case AgentRole.Probe      => probe
      case AgentRole.Extractor  => extractor
      case AgentRole.Reviewer   => reviewer
      case AgentRole.ColdReader => coldReader
      case AgentRole.Skeptic    => skeptic
      case AgentRole.Fixer      => fixer
      case AgentRole.Planner    => planner
      case AgentRole.Writer     => writer

  final case class Quota(fallthrough: ModelSettings.Fallthrough) derives ConfigReader
  final case class Block(agents: ModelSettingsConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, ModelSettings.Defaults] =
    ConfigReader[Root].from(root.root).map { read =>
      val agents = read.histmersion.agents
      ModelSettings.Defaults(
        chains = AgentRole.values.toVector.map(role => role -> Chain.Spec.chain(agents.roles.of(role))).toMap,
        fallthrough = ModelSettings.Fallthrough.roles(agents.quota.fallthrough),
        allowances = Allowance.Spec.allowances(agents.allowances),
        prices = Price.Spec.prices(agents.prices)
      )
    }
