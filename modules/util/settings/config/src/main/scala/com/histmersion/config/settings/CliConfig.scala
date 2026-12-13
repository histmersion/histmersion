package com.histmersion
package config.settings

import kernel.boundary.config.NewtypeConfig.given
import util.settings.Cli

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

import java.time.Duration

final case class CliConfig(
    serverUrl: Cli.ServerUrl,
    tokenFile: Cli.TokenFile,
    followTimeoutSeconds: Cli.Following.Timeout,
    followPollMillis: Cli.Following.Poll,
    followBackoffSeconds: Cli.Following.Backoff,
    followFailedPolls: Cli.Following.FailedPolls
) derives ConfigReader:
  def cli: Cli = Cli(serverUrl = serverUrl, tokenFile = tokenFile)

  def following: Cli.Following =
    Cli.Following(
      timeout = followTimeoutSeconds,
      poll = followPollMillis,
      backoff = followBackoffSeconds,
      failedPolls = followFailedPolls
    )

object CliConfig:
  def backupPoll: Duration = Duration.ofSeconds(5L)
  def maximumBackoff: Duration = Duration.ofSeconds(30L)
  def retryAttempts: Int = 5

  final case class Block(cli: CliConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def read(root: Config): Either[ConfigDecodingError, CliConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.cli)

  def settings(root: Config): Either[ConfigDecodingError, Cli] = read(root).map(_.cli)
