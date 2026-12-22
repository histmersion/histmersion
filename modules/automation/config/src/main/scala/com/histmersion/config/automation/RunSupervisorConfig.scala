package com.histmersion
package config.automation

import domain.automation.agents.{Engine, Lease as RunLease, RunRetention, RunSupervisor}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater
import org.ekrich.config.Config

import java.time.Duration

final case class RunSupervisorConfig(
    enabled: Boolean,
    maxConcurrentRuns: Engine.Width,
    lease: RunSupervisorConfig.Lease,
    trace: RunSupervisorConfig.Trace
) derives ConfigReader

object RunSupervisorConfig:
  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[RunSupervisorConfig] def duration(days: Days): Option[Duration] =
      Option.when(unwrap(days) > 0)(Duration.ofDays(unwrap(days).toLong))

  type Minutes = Minutes.T
  object Minutes extends Newtype[Int, Pure]:
    private[RunSupervisorConfig] def duration(minutes: Minutes): Duration =
      Duration.ofMinutes(unwrap(minutes).max(1).toLong)

  final case class Trace(keepMessagesDays: Days, pruneEveryMinutes: Minutes) derives ConfigReader

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Greater[0]]:
    private[RunSupervisorConfig] def duration(seconds: Seconds): Duration = Duration.ofSeconds(unwrap(seconds))
    private[RunSupervisorConfig] def before(one: Seconds, other: Seconds): Boolean = unwrap(one) < unwrap(other)

  final case class Lease(ttlSeconds: Seconds, renewEverySeconds: Seconds, stopGraceSeconds: Seconds)
      derives ConfigReader
  final case class Agents(agents: RunSupervisorConfig) derives ConfigReader
  final case class Root(histmersion: Agents) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, RunSupervisor.Settings] =
    ConfigReader[Root].from(root.root).flatMap { read =>
      val agents = read.histmersion.agents
      val lease = agents.lease
      Either.cond(
        Seconds.before(one = lease.renewEverySeconds, other = lease.ttlSeconds),
        RunSupervisor.Settings(
          if agents.enabled then RunSupervisor.Enabled.On else RunSupervisor.Enabled.Off,
          RunLease.Ttl.of(Seconds.duration(lease.ttlSeconds)),
          RunLease.Keeper.Grace.of(Seconds.duration(lease.stopGraceSeconds)),
          Seconds.duration(lease.renewEverySeconds),
          agents.maxConcurrentRuns,
          Days
            .duration(agents.trace.keepMessagesDays)
            .map(keep => RunRetention(keep = keep, every = Minutes.duration(agents.trace.pruneEveryMinutes)))
        ),
        ConfigDecodingError.CannotConvert(
          Nil,
          "histmersion.agents.lease.renew-every-seconds must be less than ttl-seconds"
        )
      )
    }
