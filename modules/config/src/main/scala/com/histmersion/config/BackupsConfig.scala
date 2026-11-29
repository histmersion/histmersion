package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure

import scala.concurrent.duration.FiniteDuration
import java.util.concurrent.TimeUnit
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDataBackup)
final case class BackupsConfig(
    dir: BackupsConfig.Dir,
    pgBinDir: BackupsConfig.PgBinDir,
    timeoutSeconds: BackupsConfig.TimeoutSeconds,
    requestWaitSeconds: BackupsConfig.RequestWaitSeconds,
    keep: BackupsConfig.Keep,
    restoreDrainSeconds: BackupsConfig.RestoreDrainSeconds
) derives ConfigReader

object BackupsConfig:
  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]
  type PgBinDir = PgBinDir.T
  object PgBinDir extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type RequestWaitSeconds = RequestWaitSeconds.T
  object RequestWaitSeconds extends Newtype[Int, Pure]
  type Keep = Keep.T
  object Keep extends Newtype[Int, Pure]
  type RestoreDrainSeconds = RestoreDrainSeconds.T
  object RestoreDrainSeconds extends Newtype[Int, Pure]:
    extension (s: RestoreDrainSeconds)
      def duration: FiniteDuration = FiniteDuration(math.max(0, s.value).toLong, TimeUnit.SECONDS)
