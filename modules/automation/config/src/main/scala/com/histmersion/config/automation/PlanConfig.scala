package com.histmersion
package config.automation

import domain.automation.models.{ModelRef, PlanFloors, PlanRefresh, ToolLoop}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class PlanConfig(
    quota: PlanConfig.Quota,
    providers: PlanConfig.Providers,
    doctorTimeoutSeconds: PlanConfig.Seconds
) derives ConfigReader

object PlanConfig:
  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, Pure]:
    private[PlanConfig] def seconds(minutes: Minutes): PlanRefresh.Seconds =
      PlanRefresh.Seconds.lift.carried(Seconds.of(unwrap(minutes).max(1L) * 60L))

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    private[PlanConfig] def of(count: Long): Seconds = carry(count)
    private[PlanConfig] def atLeastOne(seconds: Seconds): PlanRefresh.Seconds =
      PlanRefresh.Seconds.lift.carried(carry(unwrap(seconds).max(1L)))
    private[PlanConfig] def atLeastFive(seconds: Seconds): PlanRefresh.Seconds =
      PlanRefresh.Seconds.lift.carried(carry(unwrap(seconds).max(5L)))

  type Mode = Mode.T
  object Mode extends Newtype[String, Pure]:
    private[PlanConfig] def read(mode: Mode): PlanRefresh.Mode = unwrap(mode).trim match
      case "off"   => PlanRefresh.Mode.Off
      case "probe" => PlanRefresh.Mode.Probe
      case _       => PlanRefresh.Mode.Auto

  final case class ClaudePlan(
      floors: PlanFloors.Spec,
      refresh: Mode,
      probeModel: ModelRef.Model,
      probeMaxTokens: ToolLoop.MaxTokens,
      probeTimeoutSeconds: Seconds
  ) derives ConfigReader
  final case class ChatgptPlan(floors: PlanFloors.Spec) derives ConfigReader
  final case class Quota(
      staleMinutes: Minutes,
      defaultFloor: PlanFloors.Floor,
      margin: PlanFloors.Floor,
      pollSeconds: Seconds,
      claudePlan: ClaudePlan,
      chatgptPlan: ChatgptPlan
  ) derives ConfigReader
  final case class ClaudeCode(limitCooldownMinutes: Minutes) derives ConfigReader
  final case class Codex(appServer: Boolean) derives ConfigReader
  final case class Providers(claudeCode: ClaudeCode, codex: Codex) derives ConfigReader
  final case class Block(agents: PlanConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def probe(root: Config): Either[ConfigDecodingError, PlanRefresh.Probe] =
    ConfigReader[Root]
      .from(root.root)
      .map { read =>
        val claude = read.histmersion.agents.quota.claudePlan
        PlanRefresh.Probe(
          model = claude.probeModel,
          maxTokens = claude.probeMaxTokens,
          probeTimeout = Seconds.atLeastFive(claude.probeTimeoutSeconds),
          readTimeout = Seconds.atLeastFive(read.histmersion.agents.doctorTimeoutSeconds)
        )
      }

  def settings(root: Config): Either[ConfigDecodingError, PlanRefresh.Settings] =
    ConfigReader[Root].from(root.root).flatMap { read =>
      val quota = read.histmersion.agents.quota
      val providers = read.histmersion.agents.providers
      val floors = for
        claude <- PlanFloors.Spec.floors(quota.claudePlan.floors)
        chatgpt <- PlanFloors.Spec.floors(quota.chatgptPlan.floors)
      yield (claude, chatgpt)
      floors.left
        .map(_ => ConfigDecodingError.CannotConvert(Nil, "agents.quota.*.floors do not read"))
        .map((claude, chatgpt) =>
          PlanRefresh.Settings(
            claude = PlanRefresh.PoolSettings(claude, Mode.read(quota.claudePlan.refresh)),
            chatgpt = PlanRefresh.PoolSettings(
              chatgpt,
              if providers.codex.appServer then PlanRefresh.Mode.Auto else PlanRefresh.Mode.Off
            ),
            default = quota.defaultFloor,
            margin = quota.margin,
            gap = Minutes.seconds(quota.staleMinutes),
            poll = Seconds.atLeastOne(quota.pollSeconds),
            cooldown = Minutes.seconds(providers.claudeCode.limitCooldownMinutes)
          )
        )
    }
