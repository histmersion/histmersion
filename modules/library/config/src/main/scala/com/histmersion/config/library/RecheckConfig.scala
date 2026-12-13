package com.histmersion
package config.library

import domain.automation.subjects.Autopilot
import domain.library.acquisition.{Attempt, Recheck}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

import java.time.Duration

final case class RecheckConfig(
    perPass: RecheckConfig.Limit,
    perDay: RecheckConfig.Limit,
    attemptsKept: RecheckConfig.Kept
) derives ConfigReader:
  def settings: Recheck.Settings = Recheck.Settings(
    perPass = Recheck.Count.lift.carried(perPass),
    perDay = Recheck.Count.lift.carried(perDay),
    kept = Attempt.Kept.lift.carried(attemptsKept)
  )

object RecheckConfig:
  final case class Schedule(enabled: Autopilot.Enabled, passMinutes: Minutes, sharePercent: Recheck.Percent)
      derives ConfigReader
  final case class Managers(enabled: Autopilot.Enabled) derives ConfigReader
  final case class Agents(enabled: Autopilot.Enabled) derives ConfigReader
  final case class Autonomy(
      ingestPerDay: Autopilot.Count,
      ingestBacklogShare: Autopilot.Share,
      ingestCeiling: Autopilot.Count
  ) derives ConfigReader
  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, GreaterEqual[1L] & LessEqual[2147483647L]]:
    def duration(value: Minutes): Duration = Duration.ofMinutes(unwrap(value))

  def schedule(root: Config): Either[ConfigDecodingError, Recheck.Schedule] =
    for
      own <- ConfigReader[Schedule].from(root.getValue("histmersion.acquire.recheck"))
      managers <- ConfigReader[Managers].from(root.getValue("histmersion.agents.managers"))
      agents <- ConfigReader[Agents].from(root.getValue("histmersion.agents"))
      autopilot <- ConfigReader[Autonomy].from(root.getValue("histmersion.agents.autopilot"))
    yield Recheck.Schedule(
      enabled = own.enabled,
      managers = if agents.enabled == Autopilot.Enabled(literal = true) then managers.enabled
      else Autopilot.Enabled(literal = false),
      every = Minutes.duration(own.passMinutes),
      share = own.sharePercent,
      ingestCap = autopilot.ingestPerDay,
      backlogShare = autopilot.ingestBacklogShare,
      ingestCeiling = autopilot.ingestCeiling
    )

  type Limit = Limit.T
  object Limit extends Newtype[Int, GreaterEqual[0] & LessEqual[2147483647]]
  type Kept = Kept.T
  object Kept extends Newtype[Int, GreaterEqual[1] & LessEqual[2147483647]]
  def read(root: Config): Either[ConfigDecodingError, RecheckConfig] =
    ConfigReader[RecheckConfig].from(root.getValue("histmersion.acquire.recheck"))
