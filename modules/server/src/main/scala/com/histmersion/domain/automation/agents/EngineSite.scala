package com.histmersion
package domain.automation.agents

import com.histmersion.config.AppConfig
import com.histmersion.domain.automation.workflows.{AutomationHost, Contributions}
import com.histmersion.domain.automation.worklists.{QueueService, WorkListControllers}
import com.histmersion.plugin.AiProvider
import com.histmersion.util.jobs.{JobStops, Pinning, Workers}
import com.histmersion.util.data.maintenance.WriteGate

import javax.sql.DataSource
import scala.collection.immutable.ListMap
import com.histmersion.util.storage.Stores
import com.histmersion.util.storage.Resources
import com.histmersion.util.system.JvmHome
import com.histmersion.util.time.Timer
import com.histmersion.util.time.Pause
import com.histmersion.config.UserPaths
import com.histmersion.util.plugins.Plugin
import com.histmersion.domain.automation.approvals.ApprovalEffects
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
trait EngineSite:
  def stores: Stores
  def resources: Resources
  def jvmHome: JvmHome
  def config: AppConfig
  def ds: DataSource
  def queues: QueueService
  def workLists: WorkListControllers
  def pins: Pinning
  def jobStops: JobStops

  def workers: Workers = maintenance.workers

  def maintenance: WriteGate

  def clock: java.time.Clock
  def timer: Timer
  def pause: Pause

  def digestClock: Option[java.time.Clock]

  def userPaths: UserPaths = AgentTrees.NoEnvironment

  def aiProviders: () => ListMap[Plugin.Id, AiProvider]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sourcesToPlan: AgentsControllers.SourcesCount =
    AgentsControllers.SourcesCount(config.libraryAgents.seed.minSources.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def roundsCap: AgentsControllers.RoundsCap = AgentsControllers.RoundsCap(config.researchAgents.review.roundsCap.value)

  def roster: AgentRoster

  def contributions(a: AgentsControllers): Contributions

  def approvalEffects: ApprovalEffects

  def host(a: AgentsControllers): AutomationHost
