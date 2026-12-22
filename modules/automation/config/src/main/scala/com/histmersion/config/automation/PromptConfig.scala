package com.histmersion
package config.automation

import domain.automation.agents.generation.Canonical
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

object PromptConfig:
  final case class Agents(promptsDir: Canonical.Directory) derives ConfigReader
  final case class Block(agents: Agents) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def directory(root: Config): Either[ConfigDecodingError, Canonical.Directory] =
    ConfigReader[Root].from(root.root).map(_.histmersion.agents.promptsDir)
