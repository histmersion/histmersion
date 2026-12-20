package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import plugin.api.{AiFailure, AiRuntime, AiTurn, Plugin}
import util.runtime.Live

import java.time.{Clock, Instant}

import scala.caps.SharedCapability

final class PluginPlanReader(
    source: PluginPlanReader.Source,
    probe: Live[PlanRefresh.Probe],
    cooldown: Live[PlanRefresh.Settings],
    clock: Clock
) extends PlanRefresh.Reader:
  import PluginPlanReader.*

  def login(pool: PlanPool): PlanRefresh.Login =
    if source.reads(provider(pool)) then PlanRefresh.Login.Unknown(checkedAtTheRead)
    else PlanRefresh.Login.Missing(unread(pool))

  def read(pool: PlanPool): Either[Problems, PlanRefresh.Taken] =
    val asked = probe.current
    val request = AiRuntime.Plan.Request(
      AiTurn.Request.Model.lift.carried(asked.model),
      AiTurn.Request.MaxTokens.lift.carried(asked.maxTokens),
      Plugin.Failure.Seconds.lift.carried(pool match
        case PlanPool.ClaudePlan  => asked.probeTimeout
        case PlanPool.ChatgptPlan => asked.readTimeout)
    )
    source
      .plan(ModelRef(provider(pool), asked.model), request)
      .map(plan => taken(pool, plan, Spend.At.now(clock), cooldown.current.cooldown))

object PluginPlanReader:
  trait Source extends SharedCapability:
    def reads(provider: ModelRef.Provider): Boolean
    def plan(ref: ModelRef, request: AiRuntime.Plan.Request): Either[Problems, AiRuntime.Plan]

  def provider(pool: PlanPool): ModelRef.Provider = pool match
    case PlanPool.ClaudePlan  => ModelRef.Provider("claude-code")
    case PlanPool.ChatgptPlan => ModelRef.Provider("codex")

  private def checkedAtTheRead: PlanStanding.Reason =
    PlanStanding.Reason("the runtime's login is checked when the plan is read")

  private def unread(pool: PlanPool): PlanStanding.Reason = pool match
    case PlanPool.ClaudePlan  => PlanStanding.Reason("no claude-code runtime plugin is registered to read this plan")
    case PlanPool.ChatgptPlan => PlanStanding.Reason("no codex runtime plugin is registered to read this plan")

  def taken(pool: PlanPool, plan: AiRuntime.Plan, now: Spend.At, cooldown: PlanRefresh.Seconds): PlanRefresh.Taken =
    val source = pool match
      case PlanPool.ClaudePlan  => PlanReading.Source.Probe
      case PlanPool.ChatgptPlan => PlanReading.Source.AppServer
    PlanRefresh.Taken(
      plan.windows.map(window => reading(window, source, now, cooldown)),
      plan.refusal.map(refusal =>
        PlanStanding.Refusal(PlanStanding.Reason.lift.carried(refusal.reason), refusal.until.map(epoch))
      ),
      plan.kind.map(PlanStanding.PlanType.lift.carried(_))
    )

  def reading(
      window: AiRuntime.Plan.Window,
      source: PlanReading.Source,
      now: Spend.At,
      cooldown: PlanRefresh.Seconds
  ): PlanReading =
    val refused = window.state == AiRuntime.Plan.Window.State.Refused
    val reset = window.resetsAt.map(epoch).filter(at => Spend.At.after(later = at, earlier = now))
    PlanReading(
      window = PlanReading.Window(
        PlanReading.Limit.lift.carried(window.limit),
        PlanReading.Kind.lift.carried(window.kind),
        window.model.map(ModelRef.Model.lift.carried(_))
      ),
      used = PlanReading.Percent.of(BigDecimal(window.used.plain)),
      resetsAt =
        if refused then reset.orElse(Some(Spend.At.later(now, PlanRefresh.Seconds.count(cooldown))))
        else window.resetsAt.map(epoch),
      rejected = if refused then PlanReading.Rejected.Rejected else PlanReading.Rejected.Accepted,
      observedAt = now,
      source = source
    )

  private def epoch(seconds: AiFailure.EpochSeconds): Spend.At =
    Spend.At.of(Instant.ofEpochSecond(seconds.plain))
