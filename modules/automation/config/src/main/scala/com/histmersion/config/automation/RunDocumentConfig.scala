package com.histmersion
package config.automation

import domain.automation.agents.RunService
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class RunDocumentConfig(
    integerDigits: RunService.IntegerDigits,
    fractionalDigits: RunService.FractionalDigits,
    maxBytes: RunService.DocumentBytes
) derives ConfigReader:
  def settings: RunService.DocumentLimits = RunService.DocumentLimits(integerDigits, fractionalDigits, maxBytes)

object RunDocumentConfig:
  final case class Agents(runDocuments: RunDocumentConfig) derives ConfigReader
  final case class Block(agents: Agents) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, RunService.DocumentLimits] =
    ConfigReader[Root].from(root.root).map(_.histmersion.agents.runDocuments.settings)
