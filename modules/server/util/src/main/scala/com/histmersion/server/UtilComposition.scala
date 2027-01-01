package com.histmersion
package server

import api.kernel.BuildId
import api.settings.instance.{About, Info, UiConfig}
import config.settings.Ui
import config.settings.Layers
import domain.kernel.contribution.PluginContribution
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.paging.Paging
import operations.grant.Authorizer
import operations.registry.{Answers, Mcp, Registry}
import plugin.api.{Registry as PluginRegistry, UpstreamBudget}
import util.basemap.{BasemapControllers, BasemapJobs, BasemapService}
import util.basemap.handlers.BasemapHandlers
import util.data.credits.{CreditControllers, Credits}
import util.data.credits.handlers.CreditHandlers
import util.data.storage.{StorageBudgets, StorageCache, StorageReport, StorageReports}
import util.database.PhysicalStats
import util.database.Schema
import util.http.Http
import util.identity.Origin
import util.jobs.{Job, JobService}
import util.log.{LogControllers, LogHandlers}
import util.ocr.ConverterSupervisor
import util.plugins.{FetchChain, KnownContributions, PluginSet, RelinkRecord}
import util.plugins.guard.{Guarded, HostDownload, PluginLog}
import util.runtime.{Graph, Live}
import util.settings.{
  Restarter,
  Roles,
  SettingsControllers,
  SettingsHandlers,
  SettingsService,
  SettingsSource,
  SystemRoles
}
import util.storage.Root

import hearth.kindlings.di.DI
import io.scalaland.chimney.dsl.*

import java.time.Clock

import scala.caps.SharedCapability

final class UtilComposition(
    val settings: SettingsSource,
    val authentication: ServerAuthentication,
    val roles: Roles,
    val systemRoles: SystemRoles,
    val info: Info,
    val build: About.Build,
    val schema: Schema.Version,
    val jobs: JobService,
    val ui: Ui,
    val webBuild: BuildId,
    val basemap: BasemapService,
    val basemapSite: BasemapService.Site,
    val credits: Credits,
    val storageReports: StorageReports,
    val relinkRecord: RelinkRecord^,
    val storageBudgets: Live[StorageBudgets],
    val physicalStats: PhysicalStats,
    private val clock: Clock,
    val listLimit: Live[Paging.Size],
    val jobLimits: Job.Limits,
    val mcpLimits: Live[Mcp.Limits],
    val corpus: Option[Root],
    val agentHomes: Root,
    val reloading: Reloading^,
    val restarter: Restarter,
    val plugins: Live[PluginSet],
    val pluginHttp: Http^,
    val pluginGuard: Guarded,
    val upstreamBudgets: UpstreamBudget.Lender,
    val ids: IdSource,
    val origin: Id[Origin],
    val log: ServerLog,
    val answers: Answers,
    val converterSupervisor: ConverterSupervisor = ConverterSupervisor.none,
    val converterHealth: ConverterSupervisor.Latest = ConverterSupervisor.Latest(),
    val fetchOrder: Live[Vector[PluginRegistry.Id]] = Live.fixed(Vector.empty),
    val runGraph: Option[Graph[Layers, Http^{}]] = None
) extends SharedCapability:
  def fetchChain(
      guarded: Guarded,
      sink: PluginLog.Sink,
      download: HostDownload^,
      generation: PluginSet
  ): FetchChain^{download, upstreamBudgets} =
    FetchChain(guarded, sink, download, upstreamBudgets, generation.registered.toSet)
  lazy val page: UiConfig = ui
    .into[UiConfig]
    .withFieldConst(_.keyRequired, UiConfig.KeyRequired(literal = true))
    .withFieldConst(_.setupDue, UiConfig.SetupDue(literal = false))
    .withFieldConst(_.buildId, webBuild)
    .withFieldConst(_.mapLanguage, UiConfig.MapLanguage.lift.carried(basemapSite.language))
    .withFieldConst(_.agentsEnabled, UiConfig.AgentsEnabled(literal = false))
    .transform
  lazy val policy: ServerPolicy = DI.wire[ServerPolicy]
  lazy val authorizer: Authorizer = DI.wire[Authorizer]
  lazy val registry: Registry = Registry(authentication, authorizer, log.answers(answers))
  lazy val contributions: PluginContribution.Directory = contribution =>
    plugins.current.directory(KnownContributions.firstParty).standing(contribution)
  lazy val settingsService: SettingsService = SettingsService(settings, reloading, restarter)
  lazy val settingsControllers: SettingsControllers = SettingsControllers(settingsService, answers)
  lazy val settingsHandlers: SettingsHandlers = SettingsHandlers(settingsControllers, authorizer)
  lazy val creditControllers: CreditControllers = DI.wire[CreditControllers]
  lazy val creditHandlers: CreditHandlers = DI.wire[CreditHandlers]
  lazy val storageCache: StorageCache[StorageReport] = StorageCache(
    new Live[StorageCache.Settings]:
      def current: StorageCache.Settings = storageBudgets.current.cache
    ,
    clock
  )
  lazy val basemapRunner: BasemapJobs = new BasemapJobs(basemap, jobs)
  lazy val basemapControllers: BasemapControllers =
    new BasemapControllers(basemap, jobs, basemapRunner, basemapSite)
  lazy val basemapHandlers: BasemapHandlers = new BasemapHandlers(basemapControllers, authorizer)
  lazy val logControllers: LogControllers = LogControllers(log.service, clock, log.pages)
  lazy val logHandlers: LogHandlers = LogHandlers(logControllers, authorizer)
