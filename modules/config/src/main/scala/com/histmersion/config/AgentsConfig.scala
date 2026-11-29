package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
@movesTo(FeaturePlace.AutomationAgents)
given ConfigReader[ScheduledRefresh] =
  ConfigLayers.checking(summon[ConfigReader[Minutes]])(ScheduledRefresh.fromMinutes)

final case class AgentsConfig(
    enabled: AgentsConfig.Enabled,
    autoEnrich: AgentsConfig.AutoEnrich,
    promptsDir: AgentsConfig.PromptsDir,
    providers: AgentProvidersConfig,
    roles: AgentRolesConfig,
    prices: AgentsConfig.Prices,
    allowances: AgentsConfig.Allowances,
    allowanceCheckSeconds: AgentsConfig.AllowanceCheckSeconds,
    doctorTimeoutSeconds: AgentsConfig.DoctorTimeoutSeconds,
    budgets: AgentBudgetsConfig,
    maxConcurrentRuns: AgentsConfig.MaxConcurrentRuns,
    maxLlmCallsInFlight: AgentsConfig.MaxLlmCallsInFlight,
    step: AgentStepConfig,
    tools: AgentToolsConfig,
    trace: AgentTraceConfig,
    approvals: AgentApprovalsConfig,
    plan: AgentPlanConfig,
    scheduler: AgentSchedulerConfig,
    watchdog: AgentWatchdogConfig,
    managers: AgentManagersConfig,
    runtimes: AgentRuntimesConfig,
    quota: QuotaConfig,
    autopilot: AgentAutopilotConfig = AgentAutopilotConfig()
) derives ConfigReader

object AgentsConfig:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type AutoEnrich = AutoEnrich.T
  object AutoEnrich extends Newtype[Boolean, Pure]
  type PromptsDir = PromptsDir.T
  object PromptsDir extends Newtype[String, Pure]
  type Prices = Prices.T
  object Prices extends Newtype[String, Pure]
  type Allowances = Allowances.T
  object Allowances extends Newtype[String, Pure]
  type AllowanceCheckSeconds = AllowanceCheckSeconds.T
  object AllowanceCheckSeconds extends Newtype[Int, Pure]
  type DoctorTimeoutSeconds = DoctorTimeoutSeconds.T
  object DoctorTimeoutSeconds extends Newtype[Int, Pure]
  type MaxConcurrentRuns = MaxConcurrentRuns.T
  object MaxConcurrentRuns extends Newtype[Int, Pure]
  type MaxLlmCallsInFlight = MaxLlmCallsInFlight.T
  object MaxLlmCallsInFlight extends Newtype[Int, Pure]
