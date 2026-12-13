package com.histmersion
package config.data

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.data.backup.Backup
import util.storage.Root

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

import java.time.Duration

import scala.math.max

final case class BackupsConfig(
    dir: Root,
    pgBinDir: Root,
    timeoutSeconds: BackupsConfig.TimeoutSeconds,
    requestWaitSeconds: BackupsConfig.RequestWaitSeconds,
    keep: Backup.Keep,
    restoreDrainSeconds: BackupsConfig.RestoreDrainSeconds
) derives ConfigReader:
  def settings: Backup.Settings = Backup.Settings(
    directory = dir,
    tools = pgBinDir,
    timeout = timeoutSeconds.period,
    waitForRequest = requestWaitSeconds.period,
    keep = keep,
    drain = restoreDrainSeconds.period
  )

object BackupsConfig:
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]:
    extension (seconds: TimeoutSeconds) def period: Duration = Duration.ofSeconds(max(1, unwrap(seconds)).toLong)

  type RequestWaitSeconds = RequestWaitSeconds.T
  object RequestWaitSeconds extends Newtype[Int, Pure]:
    extension (seconds: RequestWaitSeconds) def period: Duration = Duration.ofSeconds(max(0, unwrap(seconds)).toLong)

  type RestoreDrainSeconds = RestoreDrainSeconds.T
  object RestoreDrainSeconds extends Newtype[Int, Pure]:
    extension (seconds: RestoreDrainSeconds) def period: Duration = Duration.ofSeconds(max(0, unwrap(seconds)).toLong)

  final case class Block(backups: BackupsConfig) derives ConfigReader
  final case class ConfigRoot(histmersion: Block) derives ConfigReader

  def read(config: Config): Either[ConfigDecodingError, BackupsConfig] =
    ConfigReader[ConfigRoot].from(config.root).map(_.histmersion.backups)
