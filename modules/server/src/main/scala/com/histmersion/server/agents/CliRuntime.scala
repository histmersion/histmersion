package com.histmersion
package server.agents

import com.histmersion.domain.automation.agents.{
  AgentDef,
  AgentDefinitions,
  AgentsControllers,
  AgentTrees,
  LlmCall,
  PoolSink,
  Prompts,
  RunGrant,
  RunTokens
}

import com.histmersion.config.{AppConfig, UserPaths}
import com.histmersion.domain.automation.agents.AgentRoster

import scala.jdk.CollectionConverters.*
import com.histmersion.util.storage.Stores
import com.histmersion.util.storage.Resources
import com.histmersion.util.system.JvmHome
import com.histmersion.domain.automation.agents.GenSettings
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.AutomationAgents)
final class CliRuntime(
    val app: AppConfig,
    val definitions: AgentDefinitions,
    paths: UserPaths = AgentTrees.NoEnvironment
)(using stores: Stores, resources: Resources, clock: java.time.Clock, val jvmHome: JvmHome):
  val tokens: RunTokens = RunTokens()
  val trees: AgentTrees = AgentTrees(app, definitions, paths)

  @volatile var pools: Option[PoolSink] = None

  def loopback: Boolean = app.server.host.forall(ClaudeCode.Env.isLoopback)

  def agentMcpUrl: GenSettings.AgentMcpUrl = trees.settings(AgentTrees.SettingsVersion("")).agentMcpUrl
  def quotaUrl: GenSettings.QuotaUrl = trees.settings(AgentTrees.SettingsVersion("")).quotaUrl

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def grant(call: LlmCall[?], agent: Option[AgentDef], timeoutSeconds: CliProcess.RunTimeoutSeconds): Option[RunGrant] =
    agent.map(a =>
      tokens.issue(a, call.scope, RunTokens.TtlMillis((math.max(1, timeoutSeconds.value).toLong + 60L) * 1000L))
    )

object CliRuntime:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def apply(app: AppConfig, roster: AgentRoster, paths: UserPaths = AgentTrees.NoEnvironment)(using
      stores: Stores,
      resources: Resources,
      clock: java.time.Clock,
      jvmHome: JvmHome
  ): CliRuntime =
    new CliRuntime(app, AgentDefinitions(new Prompts(Prompts.OverrideDir(app.agents.promptsDir.value)), roster), paths)
