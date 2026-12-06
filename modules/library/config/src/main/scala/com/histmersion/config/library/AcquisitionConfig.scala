package com.histmersion.config.library

import com.histmersion.domain.library.acquisition.Verdict
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import java.time.Duration
import org.ekrich.config.Config

final case class AcquisitionConfig(
    everyDays: AcquisitionConfig.Days,
    retryHours: AcquisitionConfig.Hours,
    giveUpChecks: AcquisitionConfig.Checks,
    giveUpDays: AcquisitionConfig.Days
) derives ConfigReader:
  def verdicts: Verdict.Settings = Verdict.Settings(
    every = everyDays.duration,
    retry = retryHours.duration,
    giveUpChecks = Verdict.Failures.lift.carried(giveUpChecks),
    giveUpAfter = giveUpDays.duration
  )

object AcquisitionConfig:
  type Days = Days.T
  object Days extends Newtype[Long, GreaterEqual[1L] & LessEqual[2147483647L]]:
    extension (days: Days) def duration: Duration = Duration.ofDays(unwrap(days))
  type Hours = Hours.T
  object Hours extends Newtype[Long, GreaterEqual[1L] & LessEqual[2147483647L]]:
    extension (hours: Hours) def duration: Duration = Duration.ofHours(unwrap(hours))
  type Checks = Checks.T
  object Checks extends Newtype[Int, GreaterEqual[1] & LessEqual[2147483647]]

  def settings(root: Config): Either[ConfigDecodingError, AcquisitionConfig] =
    ConfigReader[AcquisitionConfig].from(root.getValue("histmersion.acquire.recheck"))
