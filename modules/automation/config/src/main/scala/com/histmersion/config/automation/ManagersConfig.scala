package com.histmersion
package config.automation

import domain.automation.managers.{Admission, Manager, Supervisor}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater
import org.ekrich.config.Config

import java.time.Duration

final case class ManagersConfig(
    enabled: Boolean,
    tickSeconds: ManagersConfig.Seconds,
    keepEventsDays: ManagersConfig.Days,
    backoffMinutes: Manager.Config.Minutes,
    maxBackoffMinutes: Manager.Config.Minutes,
    maxFailures: Manager.Config.Count
) derives ConfigReader

object ManagersConfig:
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Greater[0]]:
    private[ManagersConfig] def duration(seconds: Seconds): Duration = Duration.ofSeconds(unwrap(seconds))

  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[ManagersConfig] def kept(days: Days): Duration =
      if unwrap(days) <= 0 then Duration.ofDays(36_500L) else Duration.ofDays(unwrap(days).toLong)

  type Runs = Runs.T
  object Runs extends Newtype[Int, Pure]

  enum Running derives CanEqual:
    case On, Off

  final case class Settings(running: Running, tick: Duration, minInterval: Duration, supervisor: Supervisor.Settings)
      derives CanEqual

  final case class Scheduler(minIntervalMinutes: Manager.Config.Minutes) derives ConfigReader
  final case class Agents(
      enabled: Boolean,
      maxConcurrentRuns: Runs,
      managers: ManagersConfig,
      scheduler: Scheduler
  ) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Settings] =
    ConfigReader[Root].from(root.root).map { read =>
      val agents = read.histmersion.agents
      val managers = agents.managers
      Settings(
        running = if agents.enabled && managers.enabled then Running.On else Running.Off,
        tick = Seconds.duration(managers.tickSeconds),
        minInterval = Duration.ofMinutes(Manager.Config.Minutes.counted(agents.scheduler.minIntervalMinutes).toLong),
        supervisor = Supervisor.Settings(
          Manager.Retries(
            base = managers.backoffMinutes,
            cap = managers.maxBackoffMinutes,
            maxFailures = managers.maxFailures
          ),
          maxRuns = Admission.Places.lift.rewrapped(agents.maxConcurrentRuns),
          managerRuns = Admission.Places.lift.rewrapped(agents.maxConcurrentRuns),
          keepEvents = Days.kept(managers.keepEventsDays)
        )
      )
    }
