package com.histmersion
package server

import com.histmersion.util.data.maintenance.WriteGate

import com.histmersion.pluginhost.Generation

import com.histmersion.config.{AppConfig, Environment, LoadedConfig, UserConfigFile, UserPaths}
import com.histmersion.api.settings.{ConfigFileInfo, ReloadReport}
import com.histmersion.util.jobs.Pinning
import com.histmersion.util.database.Transactor
import java.time.Clock
import javax.sql.DataSource
import com.histmersion.util.jobs.JobStops
import com.histmersion.util.time.Timer
import com.histmersion.util.time.SystemTimer
import com.histmersion.util.time.Pause
import com.histmersion.util.time.ThreadPause
import com.histmersion.util.storage.TextFiles
import com.histmersion.util.storage.DiskTextFiles
import com.histmersion.util.storage.Stores
import com.histmersion.util.storage.Resources
import com.histmersion.util.system.JvmHome
import com.histmersion.domain.automation.worklists.QueueService
import com.histmersion.domain.automation.worklists.WorkListControllers
import com.histmersion.domain.catalogue.evidence.passages.Passage
import com.histmersion.domain.library.sources.SourcePassages
import com.histmersion.domain.catalogue.events.EventSourceFilter
import com.histmersion.domain.library.search.FilterEventSources
import com.histmersion.util.storage.Storage
import com.histmersion.util.storage.{LineFiles, Location}

import java.nio.file.Path
import com.histmersion.util.data.DataContributions
import com.histmersion.domain.automation.AutomationData
import com.histmersion.domain.catalogue.CatalogueData
import com.histmersion.domain.media.MediaData
import com.histmersion.domain.library.LibraryData
import com.histmersion.domain.research.ResearchData
import com.histmersion.domain.personal.PersonalData
import com.histmersion.util.data.DataManagementData
import com.histmersion.util.jobs.JobsData
import com.histmersion.util.identity.IdentityData
import com.histmersion.util.database.DatabaseData
import com.histmersion.util.log.{LogData, LogFiles, LogWriter}
import com.histmersion.domain.library.sources.referrers.SourceReferrers
import com.histmersion.domain.catalogue.evidence.AttestationSourceReferrer
import com.histmersion.domain.media.links.AssetLinkSourceReferrer
import com.histmersion.domain.research.articles.ArticleSourceReferrer
import com.histmersion.domain.catalogue.events.EventSourceReferrer
import com.histmersion.util.jobs.JobSourceReferrer
import com.histmersion.domain.catalogue.places.PlaceSourceReferrer
import com.histmersion.domain.automation.goals.GoalSourceReferrer
import com.histmersion.domain.automation.worklists.WorkListSourceReferrer
import com.histmersion.util.identity.AliasTables
import com.histmersion.domain.library.sources.SourceAliasTable
import com.histmersion.domain.research.articles.ArticleAliasTable
import com.histmersion.domain.catalogue.events.EventAliasTable
import com.histmersion.domain.automation.goals.GoalAliasTable
import com.histmersion.domain.catalogue.places.PlaceAliasTable
import com.histmersion.server.instance.WebBundle
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Global, "pending G15 (no globals; everything from config)")
@movesTo(FeaturePlace.Server)
final class Deps(
    cfgNow: () => AppConfig,
    val ds: DataSource,
    val queryDs: DataSource,
    val maintenance: WriteGate,
    configFileNow: () => ConfigFileInfo,
    pluginsNow: () => Generation,
    val pins: Pinning = Pinning.none,
    val reloader: () => ReloadReport = Deps.NoReload,
    val jobStops: JobStops = JobStops(),
    loadedNow: Option[() => LoadedConfig] = None,
    val restart: Option[() => Unit] = None,
    val clock: Clock = Clock.systemUTC(),
    val environment: Environment = Environment.empty,
    val userPaths: UserPaths = UserPaths(Environment.empty, UserPaths.OsName("")),
    val timer: Timer = new SystemTimer,
    val pause: Pause = new ThreadPause,
    val memory: Option[ByteCount] = None
):

  val textFiles: TextFiles = new DiskTextFiles
  val stores: Stores = Stores.disk
  val resources: Resources = Resources.classpath(getClass.getClassLoader)
  val jvmHome: JvmHome = SystemContext.jvmHome()
  val transactor: Transactor = Transactor(ds)

  lazy val webBundle: WebBundle = WebBundle.read(resources)

  val queues: QueueService =
    QueueService(transactor, clock)

  val workLists: WorkListControllers =
    WorkListControllers(queues, maintenance, clock)

  lazy val passages: Passage.Source =
    SourcePassages(transactor)(using timer)

  lazy val eventSources: EventSourceFilter =
    FilterEventSources()

  lazy val logFiles: LogFiles =
    LogFiles(
      LineFiles(() =>
        cfg.log.dir.set
          .map(Path.of(_))
          .orElse(
            StorageLocations.root(Location.Logs, cfg, loaded, environment, userPaths).map(_.resolve("structured"))
          )
      )
    )

  lazy val logWriter: LogWriter = LogWriter(() => cfg.log, logFiles, transactor, maintenance.permits, clock)

  lazy val storage: Storage =
    StorageLocations.storage(() => cfg, () => loaded, environment, userPaths)

  val queryTransactor: Transactor = Transactor(queryDs)

  def cfg: AppConfig = cfgNow()

  def configFile: ConfigFileInfo = configFileNow()

  def plugins: Generation = pluginsNow()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def loaded: LoadedConfig = loadedNow.fold(
    LoadedConfig(
      cfg,
      UserConfigFile(
        configFile.path.map(p => java.nio.file.Path.of(p.value)),
        UserConfigFile.Loaded(configFile.loaded.loaded),
        configFile.unknownKeys.map(k => UserConfigFile.UnknownKeys(k.value))
      )
    )
  )(_())

object Deps:
  @tolerated(LintRule.Global, "pending G15 (no globals; everything from config)")
  def apply(
      cfg: AppConfig,
      ds: DataSource,
      queryDs: DataSource,
      maintenance: WriteGate = WriteGate(),
      configFile: ConfigFileInfo = ConfigFileInfo(),
      plugins: Generation = ServerPlugins.offline,
      clock: Clock = Clock.systemUTC(),
      timer: Timer = new SystemTimer,
      pause: Pause = new ThreadPause
  ): Deps =
    new Deps(
      () => cfg,
      maintenance.permits.dataSource(ds),
      maintenance.permits.dataSource(queryDs),
      maintenance,
      () => configFile,
      () => plugins,
      clock = clock,
      timer = timer,
      pause = pause
    )

  def apply(cfg: AppConfig, ds: DataSource): Deps = apply(cfg, ds, ds)

  lazy val data: DataContributions =
    DataContributions
      .of(
        List(
          AutomationData,
          CatalogueData,
          MediaData,
          LibraryData(sourceReferrers),
          ResearchData,
          PersonalData,
          DataManagementData,
          JobsData,
          IdentityData,
          LogData,
          DatabaseData
        )
      )
      .fold(problems => throw IllegalStateException(problems.mkString("; ")), identity)

  val sourceReferrers: SourceReferrers =
    SourceReferrers(
      List(
        AttestationSourceReferrer(),
        AssetLinkSourceReferrer(),
        ArticleSourceReferrer(),
        EventSourceReferrer(),
        JobSourceReferrer(),
        PlaceSourceReferrer(),
        GoalSourceReferrer(),
        WorkListSourceReferrer()
      )
    )

  val aliasTables: AliasTables =
    AliasTables(
      List(
        SourceAliasTable.table,
        ArticleAliasTable.table,
        EventAliasTable.table,
        GoalAliasTable.table,
        PlaceAliasTable.table
      )
    )

  val NoReload: () => ReloadReport = () =>
    ReloadReport(
      published = ReloadReport.Published.Unpublished,
      generation = ReloadReport.Generation(0),
      errors = List(ReloadReport.Errors("this server was started without a config file to reload"))
    )
