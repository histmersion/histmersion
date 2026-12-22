package com.histmersion
package config.automation

import domain.automation.agents.RunWatchdog
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater
import org.ekrich.config.Config

import java.time.Duration
import java.time.temporal.ChronoUnit

final case class RunWatchdogConfig(
    stallMinutes: RunWatchdogConfig.AutomaticMinutes,
    resumeMinutes: RunWatchdogConfig.Minutes,
    maxStalls: RunWatchdog.Maximum,
    heartbeatSeconds: RunWatchdogConfig.Seconds,
    interruptedResumeMinutes: RunWatchdogConfig.Minutes,
    stallGraceMinutes: RunWatchdogConfig.Minutes
) derives ConfigReader

object RunWatchdogConfig:
  type AutomaticMinutes = AutomaticMinutes.T
  object AutomaticMinutes extends Newtype[Long, Pure]:
    private[RunWatchdogConfig] def selected(value: AutomaticMinutes): Option[Duration] =
      Option.when(unwrap(value) > 0L)(Duration.ofMinutes(unwrap(value)))

  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, Greater[-1]]:
    private[RunWatchdogConfig] def duration(value: Minutes): Duration = Duration.ofMinutes(unwrap(value))

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Greater[0]]:
    private[RunWatchdogConfig] def duration(value: Seconds): Duration = Duration.ofSeconds(unwrap(value))

  final case class Timeout(timeoutSeconds: Seconds) derives ConfigReader
  final case class Providers(
      anthropic: Timeout,
      openai: Timeout,
      local: Timeout,
      claudeCode: Timeout,
      codex: Timeout,
      opencode: Timeout
  ) derives ConfigReader:
    private[RunWatchdogConfig] def longest: Duration =
      Vector(anthropic, openai, local, claudeCode, codex, opencode)
        .map(value => Seconds.duration(value.timeoutSeconds))
        .maxBy(_.toSeconds)
  final case class Agents(watchdog: RunWatchdogConfig, providers: Providers) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader

  def providerLimit(root: Config): Either[ConfigDecodingError, Duration] =
    ConfigReader[Root].from(root.root).map(_.histmersion.agents.providers.longest)

  def settings(root: Config): Either[ConfigDecodingError, RunWatchdog.Settings] =
    ConfigReader[Root].from(root.root).map { read =>
      val agents = read.histmersion.agents
      val policy = agents.watchdog
      val longest = agents.providers.longest
      val rounded = longest.truncatedTo(ChronoUnit.MINUTES)
      val automatic = (if rounded.compareTo(longest) == 0 then rounded else rounded.plusMinutes(1L))
        .plus(Minutes.duration(policy.stallGraceMinutes))
      RunWatchdog.Settings(
        stall = AutomaticMinutes.selected(policy.stallMinutes).getOrElse(automatic),
        resume = Minutes.duration(policy.resumeMinutes),
        maximum = policy.maxStalls,
        heartbeat = Seconds.duration(policy.heartbeatSeconds),
        interruptedResume = Minutes.duration(policy.interruptedResumeMinutes)
      )
    }
