package com.histmersion
package server

import api.settings.instance.{About, Info}
import config.data.{DataConfig, StorageBudgetsConfig}
import config.plugins.PluginHostConfig
import config.settings.{LayeredSettings, Layers, ReferenceConf, SystemRolesConfig, Ui}
import config.storage.StorageConfig
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.paging.Paging
import kernel.Secret
import operations.registry.{Admission, Answers, Mcp}
import plugin.api.UpstreamBudget
import util.basemap.BasemapService
import util.data.credits.Credits
import util.data.registry.Registry as DataRegistry
import util.data.storage.{FileStorageReports, StorageReports}
import util.database.{PhysicalStats, Schema, SharedState}
import util.http.Http
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.ocr.ConverterSupervisor
import util.plugins.{PluginSet, ProviderCalled, RelinkRecord}
import util.plugins.guard.Guarded
import util.runtime.{Graph, Live}
import util.settings.{Access, Reload, Restarter, Roles, SettingsFile}
import util.storage.Root

import org.ekrich.config.{Config, ConfigFactory}

import java.time.{Clock, Duration}
import java.util.Random

object TestUtilComposition:
  final case class Keyed(networks: Vector[Access.Network], key: Option[Secret[Access.Written]])

  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      keyed: Keyed = Keyed(Vector.empty, None),
      plugins: Live[PluginSet] = Live.fixed(PluginSet.empty),
      answers: Answers = UtilAnswers()
  ): UtilComposition =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    of(
      layers = layers,
      settings = LayeredSettings(
        layers,
        ReferenceConf.of(reference).catalogue,
        SettingsFile.InMemory(SharedState(None)),
        DeclaredPluginSettings(plugins, getClass.getClassLoader)
      ),
      jobs = JobService.InMemory(
        SharedState(Map.empty[Id[Job], Job]),
        TestDefaults.clock,
        Ids(TestDefaults.clock, Random(5))
      ),
      trusted = trusted,
      trustedAs = trustedAs,
      keyed = keyed,
      mcpLimits = TestDefaults.mcpLimits,
      plugins = plugins,
      relinkRecord = RelinkRecord.InMemory(None),
      storageReports = storageReports(
        DataRegistry.from(Vector.empty).fold(conflict => throw AssertionError(conflict.toString), identity),
        layers,
        Vector.empty,
        StorageReports.Discovery.none
      ),
      physicalStats = PhysicalStats.Fixed(
        Right(PhysicalStats.Database(PhysicalStats.Name("histmersion_memory"), Schema.Bytes(0L))),
        Right(Vector.empty)
      ),
      outbound = TestDefaults.offline,
      livePageSize = None,
      runtimeGraph = None,
      compositionClock = TestDefaults.clock,
      basemap = TestDefaults.basemap,
      basemapSite = TestDefaults.basemapSite,
      corpus = None,
      agentHomes = Root("target/agent-homes"),
      supervisor = ConverterSupervisor.none,
      log = TestDefaults.log,
      answers = answers,
      requestAdmission = Admission.open
    )

  def of(
      layers: Layers,
      settings: LayeredSettings,
      jobs: JobService,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      keyed: Keyed,
      mcpLimits: Mcp.Limits,
      plugins: Live[PluginSet],
      relinkRecord: RelinkRecord,
      storageReports: StorageReports,
      physicalStats: PhysicalStats,
      outbound: Http,
      livePageSize: Option[Live[Paging.Size]],
      runtimeGraph: Option[Graph[Layers, Http^{}]],
      compositionClock: Clock,
      basemap: BasemapService,
      basemapSite: BasemapService.Site,
      corpus: Option[Root],
      agentHomes: Root,
      supervisor: ConverterSupervisor,
      log: ServerLog,
      answers: Answers,
      requestAdmission: Admission
  ): UtilComposition =
    val bundledLayers: Config = layers.resolved.withFallback(ConfigFactory.parseString(TestDefaults.bundled)).resolve()
    val creditConfig =
      DataConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
    val storageBudgets =
      StorageBudgetsConfig.read(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
    UtilComposition(
      settings = settings,
      authentication = TestDefaults.authentication(
        Access(
          trusted = trusted,
          authenticated = keyed.networks,
          refused = Vector.empty,
          proxies = Vector.empty,
          hosts = Vector.empty,
          origins = Vector.empty,
          key = keyed.key,
          delegate = None
        ),
        trusted
      ),
      roles = Roles
        .of(TestDefaults.roles, trustedAs, ServerPolicy.known)
        .fold(problems => throw AssertionError(problems.toString), identity),
      systemRoles = SystemRolesConfig
        .roles(ConfigFactory.parseResources("reference.conf").resolve(), ServerPolicy.known)
        .fold(problems => throw AssertionError(problems.toString), identity),
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      build = About.Build(
        version = Info.Version("test"),
        gitCommit = None,
        commitDate = None,
        dirty = About.Build.Dirty(literal = false),
        licence = Some(About.Build.Licence("AGPL-3.0-or-later")),
        sourceUrl = Some(About.Build.Source("https://github.com/histmersion/histmersion"))
      ),
      schema = Schema.Version("116"),
      jobs = jobs,
      ui = bundledUi,
      webBuild = TestDefaults.build,
      basemap = basemap,
      basemapSite = basemapSite,
      credits = Credits(creditConfig.credits.map(_.defined)),
      relinkRecord = relinkRecord,
      storageReports = storageReports,
      storageBudgets = Live.fixed(storageBudgets),
      physicalStats = physicalStats,
      clock = compositionClock,
      listLimit = livePageSize.getOrElse(Live.fixed(Paging.Size(200))),
      jobLimits = Job.Limits(standard = Job.Limit(50), most = Job.Limit(500)),
      mcpLimits = Live.fixed(mcpLimits),
      corpus = corpus,
      agentHomes = agentHomes,
      reloading = Reloading(
        runtimeGraph.getOrElse(Graph[Layers, Http^{}](layers, TestDefaults.clock)),
        settings,
        Reload.Drain(0L)
      )(using
        TestDefaults.offline
      ),
      restarter = Restarter.manual,
      converterSupervisor = supervisor,
      plugins = plugins,
      pluginHttp = outbound,
      pluginGuard = Guarded(Duration.ofSeconds(5L), TestDefaults.clock, ProviderCalled.Journal.none),
      upstreamBudgets = UpstreamBudget.Lender.withheld,
      ids = Ids(TestDefaults.clock, Random(31)),
      origin = TestDefaults.origin,
      log = log,
      answers = answers,
      requestAdmission = requestAdmission
    )

  def storageReports(
      registry: DataRegistry,
      layers: Layers,
      dataRoots: Vector[StorageReports.Target],
      discovery: StorageReports.Discovery
  ): StorageReports =
    val storageConfig = StorageConfig
      .settings(layers.resolved.withFallback(ConfigFactory.parseString(TestDefaults.bundled)).resolve())
      .fold(problem => throw AssertionError(problem.toString), identity)
    FileStorageReports(
      registry,
      dataRoots,
      discovery,
      Live.fixed(storageConfig.limits),
      TestDefaults.clock,
      TestDefaults.volumes
    )

  def bundledPlugins: Live[PluginSet] =
    val layers = Layers
      .of(TestDefaults.bundled, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val settings = PluginHostConfig
      .settings(layers.resolved)
      .fold(problem => throw AssertionError(problem.toString), identity)
    Live.fixed(
      PluginBoot(
        getClass.getClassLoader,
        settings,
        Map.empty,
        TestDefaults.clock,
        IdSource.counting(TestDefaults.clock.instant())
      ).generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)(using TestDefaults.offline)
    )

  def bundledUi: Ui =
    Layers
      .of(TestDefaults.bundled, Layers.UserFile.none, Map.empty)
      .flatMap(layers => Ui.of(layers.resolved))
      .fold(problem => throw AssertionError(problem.toString), identity)
