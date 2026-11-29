package com.histmersion
package domain.library.workflows

import com.histmersion.config.AppConfig
import com.histmersion.domain.automation.agents.AgentsControllers
import com.histmersion.domain.library.acquisition.{AcquireCheckService, CandidateService}
import com.histmersion.util.database.Transactor

import javax.sql.DataSource

final class AcquisitionWork(
    cfg: () => AppConfig,
    ds: DataSource,
    transactor: Transactor,
    site: LibrarySite,
    val agents: AgentsControllers
):

  @volatile private var upstream: AgentUpstream = AgentUpstream.Offline

  def attach(u: AgentUpstream): Unit = upstream = u

  def acquisition: AgentUpstream = upstream

  val attempts: AcquireCheckService = AcquireCheckService(transactor)

  val oaBacklog: OaBacklog =
    OaBacklog(cfg().agents, cfg().libraryAgents, cfg().acquire.recheck, site, () => upstream, agents, attempts)

  val acquireRecheck: AcquireRecheckService =
    AcquireRecheckService(ds, attempts, cfg().acquire.recheck, site, () => upstream, agents)

  val seeding: SeedService =
    SeedService(CandidateService(transactor), cfg().agents, site, agents, () => upstream, oaBacklog)
