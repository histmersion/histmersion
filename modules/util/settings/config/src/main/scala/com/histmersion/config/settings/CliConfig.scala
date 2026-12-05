package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.Cli
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class CliConfig(serverUrl: Cli.ServerUrl, tokenFile: Cli.TokenFile) derives ConfigReader:
  def cli: Cli = Cli(serverUrl = serverUrl, tokenFile = tokenFile)

object CliConfig:
  final case class Block(cli: CliConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Cli] =
    ConfigReader[Root].from(root.root).map(_.histmersion.cli.cli)
