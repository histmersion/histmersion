package com.histmersion
package config.automation

import domain.automation.agents.RunRead
import domain.kernel.paging.Paging
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class RunReadConfig(limits: RunReadConfig.Limits, agents: RunReadConfig.Agents) derives ConfigReader:
  def settings: RunRead.Settings =
    RunRead.Settings(page = limits.search, most = limits.maxPage, facets = agents.runFacetValues)

object RunReadConfig:
  final case class Limits(search: Paging.Size, maxPage: Paging.Size) derives ConfigReader
  final case class Agents(runFacetValues: Paging.Size) derives ConfigReader
  final case class Root(histmersion: RunReadConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, RunRead.Settings] =
    ConfigReader[Root].from(root.root).map(_.histmersion.settings)
