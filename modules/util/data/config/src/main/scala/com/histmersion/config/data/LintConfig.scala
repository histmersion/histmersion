package com.histmersion
package config.data

import kernel.boundary.config.NewtypeConfig.given
import util.data.checks.LintReport

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class LintConfig(maxItems: LintReport.Limit) derives ConfigReader

object LintConfig:
  final case class Block(lint: LintConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def read(config: Config): Either[ConfigDecodingError, LintReport.Limit] =
    ConfigReader[Root].from(config.root).map(_.histmersion.lint.maxItems)
