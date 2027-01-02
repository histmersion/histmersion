package com.histmersion
package server

import api.automation.agents.RunInfo as WireRunInfo
import api.catalogue.periods.PeriodsOperations
import api.settings.instance.{About, Info}
import config.automation.{
  AgentStateConfig,
  AutoApprovalsConfig,
  AutopilotConfig,
  FocusConfig,
  GenerationConfig,
  ManagersConfig,
  RunDocumentConfig,
  RunReadConfig,
  RunSupervisorConfig,
  RunTokenConfig,
  RunWatchdogConfig,
  SchedulerConfig,
  StepConfig
}
import config.basemap.BasemapConfig
import config.catalogue.{EventsConfig, PeriodsConfig, PlacesConfig}
import config.data.{BackupsConfig, ClusterConfig, DataConfig, LintConfig}
import config.database.DatabaseConfig
import config.http.HttpConfig
import config.library.{
  CandidateSweepConfig,
  DiscoveryConfig,
  IngestConfig,
  LibraryConfig,
  OcrConfig,
  WatchManagerConfig
}
import config.media.MediaConfig
import config.ocr.OcrRuntimeConfig
import config.plugins.{FetchChainConfig, PluginHostConfig, PluginsConfig}
import config.research.{ResearchConfig, ResearchManagersConfig}
import config.settings.{
  AccessConfig,
  LayeredSettings,
  Layers,
  LogConfig,
  ReferenceConf,
  ReloadConfig,
  RolesConfig,
  SystemRolesConfig,
  Ui
}
import domain.automation.activity.Timeline
import domain.automation.agents.{
  AgentDefinition,
  AgentStateService,
  Checkpoint,
  Engine,
  JsonCheckpoint,
  Lease,
  PostgresAgentStateRepository,
  RunControllers,
  RunDocuments,
  RunModels,
  RunSelection,
  RunService,
  RunState,
  RunSteps,
  RunSupervisor,
  RunToken,
  RunTokens,
  StepState,
  StepTokens,
  ToolName
}
import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository, StoredProposals}
import domain.automation.autopilot.{AutopilotService, PostgresAutopilotRepository}
import domain.automation.focus.{FocusService, PostgresFocusRepository}
import domain.automation.goals.{
  GoalControllers,
  GoalRecordService,
  GoalReferable,
  GoalService,
  GoalsFile,
  PostgresGoalRepository
}
import domain.automation.managers.{
  ManagerService,
  PostgresManagerRepository,
  PostgresScheduleRepository,
  ScheduleService
}
import domain.automation.models.{
  Answer,
  Budgets,
  CodexHome,
  JsonAnswer,
  Message,
  ModelClients,
  ModelCooldownService,
  ModelRef,
  ModelStep,
  PlanPoolService,
  PluginModelClients,
  PostgresModelCooldownRepository,
  PostgresModelSettingsRepository,
  PostgresPlanPoolRepository,
  PostgresSpendHistory,
  ReservingClients,
  ToolLoop,
  Usage
}
import domain.automation.scheduler.{PostgresSchedulerRepository, SchedulerService}
import domain.automation.subjects.{PostgresSubjectRepository, SubjectService}
import domain.automation.workflows.{ApprovalEffect, Contributions, Flow, ManagerKindDefinition, ObjectiveProgress}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.catalogue.events.EventReadService
import domain.catalogue.events.{
  Event,
  EventImportService,
  EventJobs,
  EventService,
  GeometryCodec,
  PostgresEventImportRepository,
  PostgresEventRepository,
  PostgresEventSourceReferences
}
import domain.catalogue.evidence.{
  AttestationService,
  EventLinkService,
  EventMatcher,
  PostgresAttestationRepository,
  PostgresAttestationSourceReferences,
  PostgresEventLinkRepository
}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.gazetteer.{
  CatalogueJobs,
  FindingCheck,
  FindingCheckService,
  Gazetteer,
  GazetteerControllers,
  GazetteerService,
  Geocode,
  PostgresFindingCheckRepository,
  PostgresGazetteerRepository
}
import domain.catalogue.periods.{PeriodoDataset, PeriodService, PeriodsSources, PostgresPeriodRepository}
import domain.catalogue.places.PictureSiteService
import domain.catalogue.places.PostgresPictureSites
import domain.catalogue.places.{
  FindingPlacements,
  PictureCatalogueService,
  PictureCategoryService,
  Place,
  PlaceCheckService,
  PlacesControllers,
  PlaceScopeService,
  PlaceService,
  PostgresPictureCatalogue,
  PostgresPictureCategories,
  PostgresPlaceCheckRepository,
  PostgresPlaceRepository,
  PostgresPlaceScopeRepository,
  PostgresPlaceSourceReferrer,
  Referrers,
  ShapeCache
}
import domain.catalogue.places.{PictureEquivalentsService, PostgresPictureEquivalents}
import domain.catalogue.places.refinement.{PostgresRepository as RefinementRepository, Service as RefinementService}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import domain.library.acquisition.{
  AssessmentService,
  Attempt,
  AttemptService,
  CandidateService,
  ChainFetching,
  Discovery,
  Fulfilment,
  HttpCandidates,
  HttpScholarly,
  PostgresAssessmentRepository,
  PostgresAttemptRepository,
  PostgresCandidateRepository,
  PostgresUpstreamQuotaRepository,
  PostgresWorklistRepository,
  Retraction,
  UpstreamQuotaService,
  WorklistService
}
import domain.library.checks.{CheckService as SourceChecks, PostgresCheckRepository}
import domain.library.citations.{CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.formatting.MarkdownParser
import domain.library.ingest.PostgresQueueItemRepository
import domain.library.ingest.QueueItemService
import domain.library.ingest.{AcquisitionItems, ConversionService, HttpConversion, Ingest, StoredOriginals, Worker}
import domain.library.notes.stored.NoteYaml
import domain.library.query.QueryService
import domain.library.search.{
  GoalLinks,
  PostgresSearchRepository,
  PostgresSourcePlacesRepository,
  SearchService,
  SourcePlacesService
}
import domain.library.sources.{
  AttestationSourceReferrer,
  AutomationSourceReferrer,
  EventSourceReferrer,
  LibraryLinkAliases,
  MediaReferrer,
  PostgresCoverSources,
  PostgresFigureSources,
  PostgresPassageSource,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Source,
  SourceService
}
import domain.library.stored.StoredIngest
import domain.media.assets.AssetRepo
import domain.media.assets.IdentityService
import domain.media.assets.MediaRepo
import domain.media.assets.PictureService
import domain.media.assets.ReadService
import domain.media.assets.{
  Asset,
  Bytes,
  CardRepo,
  CardService,
  DisplayedRepo,
  DisplayService,
  NewFigure,
  ProviderAsset
}
import domain.media.assets.{AssetService, CatalogueTargetFacts, FigureHeader, IdentityStore, PictureControllers}
import domain.media.assets.{LicenceCheck, PostgresLicenceCheck}
import domain.media.covers.{CoverCandidateStore, CoverFiles, CoverService, OpenLibraryService}
import domain.media.figures.{FigureStore, IllustrationService}
import domain.media.imports.{ImportStore, MediaStore}
import domain.media.links.AssetLinkRepo
import domain.media.links.AssetLinkService
import domain.media.links.{CatalogueLinkAliases, PostgresMediaReferences}
import domain.personal.{
  BookmarkService,
  NoteService,
  PostgresBookmarkRepository,
  PostgresNoteRepository,
  PostgresReadMarkRepository,
  PostgresSeenRepository,
  ReadingService,
  SeenService
}
import domain.research.articles.{
  ArticleService,
  GoalLinkFollower,
  PostgresArticleRepository,
  ResearchLinkAliases,
  ResearchReferrer
}
import domain.research.articles.review.{LedgerService, PostgresLedgerRepository}
import kernel.Secret
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.converter.Conversion
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Undecodable
import plugin.api.{Credential, Plugin, Registry}
import server.data.{Contributions as DataContributions, DataCheck, InstalledStores}
import server.views.{ArticleMentioning, ArticleReadable, ArticleReferable, ArticleTitles, PictureReferable}
import util.basemap.{
  Basemap,
  BasemapRetry,
  BasemapService,
  BasemapStore,
  HttpBasemapFetch,
  PmTiles,
  RasterTerrainSampler,
  TerrainSampler
}
import util.data.cluster.{Cluster, Supervisor}
import util.data.credits.Credits
import util.data.exchange.Carried
import util.data.maintenance.Relocation
import util.data.storage.{FileStorageReports, StorageReports}
import util.database.{Database, DatabaseSettings, Instance, Migrator, SharedMemory, SharedState}
import util.http.Response
import util.http.{Header, Http, Request, Url}
import util.identity.{
  IdentityExchange,
  Ids,
  Origin,
  OriginService,
  PostgresIdentityExchange,
  PostgresOriginRepository,
  PostgresRecordRepository,
  RecordService
}
import util.jobs.{Job, JobService, PostgresJobRepository, RunJobs}
import util.log.{JournalFiles, LogInbox, LogService, LogWriter, PostgresLogRepository, Trace, TracedTransactor, Tracing}
import util.nonempty.NonEmptyVector
import util.ocr.{ConverterRuntime, ConverterSupervisor}
import util.plugins.Grants
import util.plugins.PluginSet
import util.plugins.ProviderCalled
import util.plugins.{RelinkRecord, StoredRelinkRecord}
import util.plugins.guard.{GrantedAiRun, Guarded, HeldHomes, HostDownload}
import util.process.Processes
import util.runtime.Response as StreamResponse
import util.runtime.{Graph, Live, Periodic, Scope, Serial, Startup}
import util.settings.{Access, OwnerKey, Page, Reload, Setting, Write}
import util.storage.{Content, Files, Key, Location, Root, Watcher}

import hearth.kindlings.sconfigderivation.ConfigReader
import io.netty.buffer.{ByteBufAllocator, UnpooledByteBufAllocator}
import io.scalaland.chimney.dsl.*
import org.ekrich.config.ConfigValueFactory
import scribe.Logger
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.security.SecureRandom
import java.time.{Clock, Duration}
import java.util.concurrent.TimeUnit

import scala.caps.CapSet
import scala.concurrent.duration.Duration as ScalaDuration
import scala.jdk.CollectionConverters.*

object Serving:
  def listening(hosts: Vector[String]): PluginModelClients.Listening =
    if hosts.nonEmpty && hosts.forall(host => Set("127.0.0.1", "localhost", "::1").contains(host)) then
      PluginModelClients.Listening.Loopback
    else PluginModelClients.Listening.Remote

  trait Listening:
    def listening(composition: Composition^, port: Int, stop: ServerStop): ServerExit

  object Listening:
    def untilStopped: Listening = (_, _, stop) =>
      val asked = stop.awaited()
      Logger.root.info(s"restarting: exit ${asked.code.toString}, for the service to start the server again")
      asked

  def netty: NettyConfig = NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio)

  final case class Listened[B](port: Int, bindings: List[B])

  def listened[B](hosts: List[String], port: Int)(start: (String, Int) => B)(portOf: B => Int): Listened[B] =
    hosts match
      case Nil           => listened(List("127.0.0.1"), port)(start)(portOf)
      case first :: rest =>
        val primary = start(first, port)
        val chosen = portOf(primary)
        Listened(chosen, primary :: rest.map(host => start(host, chosen)))

  private def cluster(
      context: SystemContext^,
      runtime: Option[ConverterRuntime],
      settings: Cluster.Settings,
      database: DatabaseSettings
  ): Supervisor = runtime match
    case None        => Supervisor.none
    case Some(local) =>
      Supervisor.chosen(
        Supervisor.Layout.bundled(home = local.home, data = local.data),
        settings,
        database,
        if context.platform == SystemContext.Platform.MacOs then Cluster.Platform.MacOs else Cluster.Platform.Linux,
        new Supervisor.Reporter:
          def record(event: Supervisor.Event): Unit = event match
            case Supervisor.Event.StopFailed(_, _) | Supervisor.Event.StopProblems(_) =>
              Logger.root.error(s"bundled PostgreSQL: ${event.toString}")
            case other => Logger.root.info(s"bundled PostgreSQL: ${other.toString}")
      )

  def selfCheck(bundled: Bundled, allocator: ByteBufAllocator, clock: Clock): ServerExit =
    val resources = for
      _ <- Bundled.text(bundled.loader, Key("reference.conf"))
      _ <- Bundled.text(bundled.loader, Key("web/index.html"))
      _ <- Bundled.text(bundled.loader, Key("web/main.js"))
      _ <- Bundled.text(bundled.loader, Key("web/style.css"))
      _ <- Bundled.text(bundled.loader, Key("web/build-id.txt"))
      _ <- Bundled.text(bundled.loader, Key("db/migration/index.txt"))
      _ <- Files.bundled(Location.Install, bundled.loader, Key("db/migration")).left.map(_.toString)
      _ <- Layers.of(bundled.reference, Layers.UserFile.none, Map.empty).left.map(_.toString)
    yield ()
    val ready = resources.isRight && bundled.built.isDefined && Startup.timeZones.isRight &&
      allocator.getClass.getName == classOf[UnpooledByteBufAllocator].getName &&
      netty.eventLoopConfig.serverChannel.getName == "io.netty.channel.socket.nio.NioServerSocketChannel"
    if !ready then
      Logger.root.error(s"native self-check failed: tzdb, unpooled NIO or bundled resources: ${resources.toString}")
      ServerExit.Failed
    else scriptedSelfCheck(bundled, clock)

  private def scriptedSelfCheck(bundled: Bundled, clock: Clock): ServerExit =
    val catalogue = ReferenceConf.of(bundled.reference).catalogue
    catalogue.setting(Setting.Key("histmersion.db.url")) match
      case Some(url) if url.default.isEmpty && url.variable.isDefined =>
        RunCheckClients
          .open(bundled, clock)((clients, spending) => checkedRun(bundled, clock, clients, spending))
          .fold(
            problems =>
              Logger.root.error(s"scripted run self-check failed: ${problems.toString}")
              ServerExit.Failed
            ,
            exit =>
              if exit == ServerExit.Stopped then
                Logger.root.info(
                  s"hello from the capture-checked native server: reference.conf read, " +
                    s"${catalogue.settings.size.toString} settings, no default database; " +
                    "JDK tzdb, resources, main-thread config, unpooled NIO; " +
                    "scripted command-line model checkpoint replayed after resume; dry writes skipped"
                )
              else Logger.root.error("scripted run self-check failed its checkpoint, replay or dry-write assertions")
              exit
          )
      case _ =>
        Logger.root.error("reference.conf must declare histmersion.db.url by its variable alone, with no default")
        ServerExit.Failed

  private def checkedRun(
      bundled: Bundled,
      clock: Clock,
      clients: ModelClients,
      spending: ReservingClients.Settings
  ): Either[Problems, ServerExit] =
    given Creator = Creator.unrecorded
    val configured = for
      layers <- Layers.of(bundled.reference, Layers.UserFile.none, Map.empty).left.map(NonEmptyVector.one(_))
      documents <- RunDocumentConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-documents"))))
      policy <- RunSupervisorConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents"))))
      watchdog <- RunWatchdogConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.watchdog"))))
      limits <- StepConfig
        .limits(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.step"))))
      tokenGrace <- RunTokenConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-tokens"))))
      scratch <- AgentStateConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.state"))))
      reading <- RunReadConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-facet-values"))))
    yield (documents, policy, watchdog, limits, tokenGrace, scratch, reading)
    configured.flatMap { (documents, policy, watchdog, limits, tokenGrace, scratch, reading) =>
      val ids = IdSource.counting(clock.instant())
      val memory = SharedMemory()
      val storage = RunStorage.inMemory(memory, clock, ids, RunDocuments(Live.fixed(documents)))
      val calls = memory.cell(0)
      val phase = memory.cell(0)
      val writes = memory.cell(0)
      val codec = JsonCheckpoint.of[WireRunInfo.Resume]
      val question = ToolLoop.Step(
        ToolLoop.System("Answer with an empty JSON object."),
        Message.Text("Check the scripted runtime."),
        Vector.empty,
        JsonAnswer.of[WireRunInfo.Resume](Answer.Shape(Answer.Schema("{\"type\":\"object\"}"), None)),
        limits.maxIterations,
        limits.maxTokens
      )
      val tokens = RunTokens(clock, SecureRandom(), memory.cell(Vector.empty))
      val authorizer = Authorizer(new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
      val contributed =
        Contributions[CapSet^{}](Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty)
      val whole = new RunModels.Whole:
        def request(
            definition: AgentDefinition.Name,
            known: Vector[ToolName],
            offered: Vector[ToolName],
            token: Secret[RunToken.Text]
        ): ModelStep = ModelStep(None, known, Vector.empty, None, None)
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("self-check"))
        override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] = Some(RunJobs.Version(1))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          val models = RunModels(
            record,
            steps,
            Principal.Local,
            contributed,
            authorizer,
            StepTokens(tokens, authorizer, tokenGrace),
            clients,
            spending,
            whole,
            limits = Live.fixed(limits),
            selection = RunSelection.single
          )
          models
            .model(
              AgentDefinition.EnrichFindings,
              Checkpoint.Name("scripted-model"),
              ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet")),
              question,
              codec,
              StepState.MaxRetries.lift.carried(limits.retries),
              watchdog.stall,
              Vector.empty
            ) { answer =>
              val _ = calls.updateAndGet(_ + 1)
              Right(answer)
            }
            .flatMap { answer =>
              if phase.get() == 0 then
                phase.set(1)
                Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)))
              else
                steps
                  .code(Checkpoint.Name("dry-write"), codec) { writing =>
                    writing.write(Checkpoint.Output("{\"selfCheck\":true}")) {
                      val _ = writes.updateAndGet(_ + 1)
                      Right(answer)
                    }(answer)
                  }
                  .map(_ => ())
            }
      val engine = Engine(
        storage.runs,
        storage.journal,
        storage.leases,
        workflows,
        clock,
        memory,
        RunErrors(ServerAnswers(), ids, EnrichmentWording()),
        Live.fixed(watchdog),
        Live.fixed(policy.retention)
      )
      for
        caps <- spending.spending
        lease <- storage.leases.takeOver(Lease.Name.agents, Lease.Owner("self-check"), policy.ttl)
        _ <- engine.reconcile(lease)
        controller = RunControllers(
          storage.runs,
          storage.journal,
          engine,
          CheckSupervisor(lease),
          new RunControllers.Defaults:
            def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun] =
              Right(caps.budgets.run)
          ,
          Live.fixed(scratch),
          Live.fixed(reading),
          clock
        )
        queued <- controller.start(
          WireRunInfo.Start(
            WireRunInfo.Pipeline("self-check"),
            WireRunInfo.Target("fixture"),
            params = None,
            dryRun = Some(WireRunInfo.Dry(literal = true)),
            model = None,
            budgetUsd = None,
            budgetTokens = None,
            acquireItem = None,
            goal = None,
            parent = None,
            createdBy = None,
            via = None,
            fix = None,
            rounds = None,
            title = None,
            kind = None,
            query = None,
            topics = None,
            tags = None,
            modelFor = None
          ),
          Principal.Local
        )
        id = Id.lift[RunJobs.Row].carried(queued.id)
        paused <- engine.execute(lease, id)
        _ <- controller.control(
          queued.id,
          Engine.Action.Resume,
          WireRunInfo.Resume(budgetUsd = None, budgetTokens = None)
        )
        done <- engine.execute(lease, id)
        attempts <- storage.journal.attempts(id)
      yield
        if paused.state == RunState.Paused && done.state == RunState.Done && done.row.dry == RunJobs.Dry.Yes &&
          calls.get() == 1 && writes.get() == 0 && attempts.size == 2 &&
          attempts.forall(_.checkpoint.state == StepState.Done) && attempts.lastOption.exists(_.wouldWrite.isDefined) &&
          attempts.headOption.exists(attempt =>
            attempt.actualModel.contains(ModelRef.Wire("scripted-cli")) && attempt.usage.input == Usage.Tokens(10L)
          )
        then ServerExit.Stopped
        else ServerExit.Failed
    }

  final private class CheckSupervisor(held: Lease) extends RunSupervisor:
    def lease: Option[Lease] = Some(held)
    def start()(using Scope): Either[Problems, Unit] = Right(())
    def awaken(): Unit = ()
    def quiesced[A](work: => Either[Problems, A]): Either[Problems, A] = work
    def close(): Either[Problems, Unit] = Right(())

  private def owned(directory: Root, access: Access, source: SecureRandom): Either[Problems, OwnerKey] =
    access.ownKey match
      case Some(configured) => Right(OwnerKey.Configured(configured))
      case None             => kept(directory, OwnerKey.file, source)

  private def kept(directory: Root, file: Key, source: SecureRandom): Either[Problems, OwnerKey] =
    for
      files <- Files.mount(Location.Credentials, directory)
      stored <-
        if files.exists(file) then
          files
            .read(file)
            .map(content => summon[Codec[String, OwnerKey.Text, CodecFormat.TextPlain]].decode(content.text))
            .map {
              case DecodeResult.Value(text) => Some(text)
              case _                        => None
            }
        else Right(None)
      owner = OwnerKey.kept(stored, source)
      _ <- owner match
        case OwnerKey.Drawn(_, line) =>
          files.writePrivate(file, Content.utf8(line.shown)).map { _ =>
            Logger.root.info(s"created an API key in ${files.path(file).shown}")
          }
        case OwnerKey.Configured(_) | OwnerKey.Stored(_) => Right(())
    yield owner

  def serve(context: SystemContext^, bundled: Bundled, listening: Listening): ServerExit =
    run(context, bundled, listening, SpanCorrecting.Start.Serve)

  def correctSpans(context: SystemContext^, bundled: Bundled): ServerExit =
    run(context, bundled, Listening.untilStopped, SpanCorrecting.Start.CorrectSpans)

  def dataCheck(context: SystemContext^, bundled: Bundled, url: String, report: String): ServerExit =
    val asked = context.environment.updated("HISTMERSION_DB_URL", url)
    val (directory, name) = report.splitAt(report.lastIndexOf('/') + 1)
    val checked = for
      (_, _, _, layers) <- layered(reference = bundled.reference, environment = asked, userHome = context.userHome)
      database <- DatabaseConfig.settings(layers.resolved).left.map(_.sentence)
      root <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(directory)).left.map(_.toString)
      key <- ConfigReader[Key].from(ConfigValueFactory.fromAnyRef(name)).left.map(_.toString)
      files <- Files.mount(Location.Scratch, root).left.map(_.toString)
    yield Database.open(database, Instance.Holder("histmersion-data-check")) { opened =>
      DataCheck(opened.transactor, DataContributions.all, DataCheck.fetch)
        .report(DataCheck.target(url))
        .flatMap { found =>
          files.write(key, Content.utf8(DataCheck.json(found))).map { _ =>
            Logger.root.info(s"data check: ${DataCheck.summary(found)}; the report is $report")
            DataCheck.exit(found)
          }
        }
    }
    checked match
      case Right(Right(Right(exit)))    => exit
      case Right(Right(Left(problems))) =>
        Logger.root.error(s"the data check could not finish: ${problems.toString}")
        ServerExit.Failed
      case Right(Left(problems)) =>
        Logger.root.error(s"the database could not be opened: ${problems.toString}")
        ServerExit.Failed
      case Left(problem) =>
        Logger.root.error(s"the data check could not start: $problem")
        ServerExit.Failed

  def plugins(context: SystemContext^, bundled: Bundled, report: Root): ServerExit =
    val written = for
      (_, _, _, layers) <- layered(
        reference = bundled.reference,
        environment = context.environment,
        userHome = context.userHome
      )
      client <- HttpConfig.settings(layers.resolved).left.map(_.toString)
      pluginHost <- PluginHostConfig.settings(layers.resolved).left.map(_.toString)
      name <- report.fileName.toRight("the report needs a file name")
      folder <- Files.mount(Location.Plugins, report.parent).left.map(_.toString)
      rows = Http.open(client) {
        val boot =
          PluginBoot(bundled.loader, pluginHost, context.environment, context.clock, Ids(context.clock, SecureRandom()))
        val configuration = PluginsConfig.of(layers.resolved, context.environment)
        val found = boot.discovered
        val set = boot.generation(found, layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)
        PluginInventory.rows(found, set, info => configuration.grants(info, bundled.loader))
      }
      _ <- folder.write(name, Content.utf8(PluginInventory.text(rows))).left.map(_.toString)
    yield rows.size
    written match
      case Right(count) =>
        Logger.root.info(s"plugin inventory: ${count.toString} lines")
        ServerExit.Stopped
      case Left(reason) =>
        Logger.root.error(s"the plugin inventory could not be written: $reason")
        ServerExit.Failed

  private def layered(
      reference: String,
      environment: Map[String, String],
      userHome: String
  ): Either[String, (Root, Key, StoredSettingsFile, Layers)] =
    val settingsFile = Layers.UserFile.located(environment, userHome)
    for
      root <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(settingsFile.directory)).left.map(_.toString)
      settingsKey <- ConfigReader[Key].from(ConfigValueFactory.fromAnyRef(settingsFile.name)).left.map(_.toString)
      backup <- ConfigReader[Key].from(ConfigValueFactory.fromAnyRef(s"${settingsFile.name}.bak")).left.map(_.toString)
      backupName <- ConfigReader[Write.Backup]
        .from(ConfigValueFactory.fromAnyRef(s"${settingsFile.name}.bak"))
        .left
        .map(_.toString)
      stored = StoredSettingsFile(root, file = settingsKey, backup = backup, backupName = backupName)
      written <- stored.read.left.map(_.toString)
      included <- LayeredSettings.included(written, stored).left.map(_.toString)
      userFile = Layers.UserFile.of(Some(settingsFile.path), written, included)
      layers <- Layers.of(reference, userFile, environment).left.map {
        case unreadable @ Setting.Problem.Unreadable(_) => unreadable.toString
        case refused @ (Setting.Problem.Mistyped(_, _) | Setting.Problem.Malformed(_) |
            Setting.Problem.Undeclared(_)) =>
          refused.sentence.toString
      }
    yield (root, settingsKey, stored, layers)

  private def run(
      context: SystemContext^,
      bundled: Bundled,
      listening: Listening,
      start: SpanCorrecting.Start
  ): ServerExit =
    val reference = bundled.reference
    val index = bundled.index
    val built = bundled.built
    val loader = bundled.loader
    def document(raw: String): Either[Problems, PeriodsOperations.DatasetBody] =
      summon[Codec[String, PeriodsOperations.DatasetBody, CodecFormat.TextPlain]].decode(raw) match
        case DecodeResult.Value(body)      => Right(body)
        case failure: DecodeResult.Failure =>
          Left(
            Undecodable.Failure
              .of(failure, None)
              .map(cause => Undecodable(Undecodable.Input("body"), cause))
          )
    def fetch(http: Http)(url: Url): Either[Problems, PeriodsOperations.DatasetBody] =
      http.send(Request.get(url)).flatMap(response => document(response.body.text))
    val environment = context.environment
    val userHome = context.userHome
    val clock = context.clock
    val started = for
      (root, settingsKey, stored, layers) <- layered(
        reference = reference,
        environment = environment,
        userHome = userHome
      )
      database <- DatabaseConfig.settings(layers.resolved).left.map(_.sentence)
      configuredAccess <- AccessConfig.access(layers.resolved).left.map(_.toString)
      owner <- owned(root, configuredAccess, SecureRandom()).left.map(_.toString)
      assistant <- kept(root, OwnerKey.assistantFile, SecureRandom()).left.map(_.toString)
      access = configuredAccess.keyedBy(owner = owner, assistant = assistant)
      sessionLifetime <- ConfigReader[SessionKey.Lifetime]
        .from(layers.resolved.getValue("histmersion.auth.session-hours"))
        .left
        .map(_.toString)
      catalogue = ReferenceConf.of(reference).catalogue
      roles <- RolesConfig.roles(layers, catalogue, ServerPolicy.known).left.map(_.toString)
      systemRoles <- SystemRolesConfig.roles(layers.resolved, ServerPolicy.known).left.map(_.toString)
      ui <- Ui.of(layers.resolved).left.map(_.toString)
      source <- ConfigReader[About.Build.Source]
        .from(layers.resolved.getValue("histmersion.server.source-url"))
        .left
        .map(_.toString)
      reload <- ReloadConfig.settings(layers.resolved).left.map(_.toString)
      periodsConf <- PeriodsConfig.settings(layers.resolved).left.map(_.toString)
      basemapConf <- BasemapConfig.settings(layers.resolved).left.map(_.toString)
      basemapRoot <- BasemapMounts
        .rootOf(environment, userHome, basemapConf)
        .left
        .map(_.toString)
      dataConf <- DataConfig.settings(layers.resolved).left.map(_.toString)
      placesConf <- PlacesConfig.settings(layers.resolved).left.map(_.toString)
      pointAreaKinds = Gazetteer.PointAreaKinds.listed(
        placesConf.sources.pointAreaKinds.transformInto[Gazetteer.PointAreaKinds]
      )
      maxPage <- ConfigReader[PlacesControllers.Limits.MaxPage]
        .from(layers.resolved.getValue("histmersion.limits.max-page"))
        .left
        .map(_.toString)
      jobPage <- ConfigReader[Job.Limit]
        .from(layers.resolved.getValue("histmersion.limits.job-list"))
        .left
        .map(_.toString)
      jobMost <- ConfigReader[Job.Limit]
        .from(layers.resolved.getValue("histmersion.limits.max-page"))
        .left
        .map(_.toString)
      activityPage <- ConfigReader[Timeline.Limit]
        .from(layers.resolved.getValue("histmersion.limits.activity-list"))
        .left
        .map(_.toString)
      activityMost <- ConfigReader[Timeline.Limit]
        .from(layers.resolved.getValue("histmersion.limits.max-page"))
        .left
        .map(_.toString)
      dataRoot <- ConfigReader[Root].from(layers.resolved.getValue("histmersion.init.data-dir")).left.map(_.toString)
      restartCode <- ConfigReader[ServerExit.Code]
        .from(layers.resolved.getValue("histmersion.server.restart-exit-code"))
        .left
        .map(_.toString)
      graph = Graph[Layers, Http^{}](layers, clock)
      build <- built.toRight(s"the web page's build id (${WebPage.buildResource}) is missing or no build id")
      client <- HttpConfig.settings(layers.resolved).left.map(_.toString)
      pluginHost <- PluginHostConfig.settings(layers.resolved).left.map(_.toString)
      fetchChain <- FetchChainConfig.settings(layers.resolved).left.map(_.toString)
      library <- LibraryConfig.settings(layers.resolved).left.map(_.toString)
      sourceLint <- LibraryConfig.checks(layers.resolved).left.map(_.toString)
      lintLimit <- LintConfig.read(layers.resolved).left.map(_.toString)
      media <- MediaConfig.settings(layers.resolved).left.map(_.toString)
      timeline <- LibraryConfig.timeline(layers.resolved).left.map(_.toString)
      research <- ResearchConfig.settings(layers.resolved).left.map(_.toString)
      ingest <- IngestConfig.settings(layers.resolved).left.map(_.toString)
      ocr <- OcrConfig.settings(layers.resolved).left.map(_.toString)
      discoverySettings <- DiscoveryConfig.settings(layers.resolved).left.map(_.toString)
      scholarlySettings <- DiscoveryConfig.scholarly(layers.resolved).left.map(_.toString)
      candidateAddresses <- CandidateSweepConfig.addresses(layers.resolved).left.map(_.toString)
      fallbackSpool <- ConfigReader[Root]
        .from(ConfigValueFactory.fromAnyRef(s"${context.temporary}/histmersion-acquire"))
        .left
        .map(_.toString)
      runtimeConfig <- OcrRuntimeConfig.settings(layers.resolved).left.map(_.toString)
      processes = Processes.launching(Map.empty)
      serverHome <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(userHome)).left.map(_.toString)
      fallbackHome = processes.executable.map(_.parent.parent).getOrElse(root)
      fallbackData <- ConfigReader[Root]
        .from(
          ConfigValueFactory.fromAnyRef(
            if context.platform == SystemContext.Platform.MacOs then
              s"$userHome/Library/Application Support/Histmersion"
            else
              environment
                .get("XDG_DATA_HOME")
                .filter(_.nonEmpty)
                .fold(s"$userHome/.local/share/histmersion")(_ + "/histmersion")
          )
        )
        .left
        .map(_.toString)
      install <- Files.mount(Location.Install, fallbackHome).left.map(_.toString)
      detected = Option
        .when(!environment.contains("HISTMERSION_RUNTIME") && install.executable(Key("pg/bin/pg_ctl")))(fallbackHome)
      runtime = runtimeConfig.runtime(fallbackHome = fallbackHome, fallbackData = fallbackData, detected = detected)
      relocationSettings <- BackupsConfig.read(layers.resolved).left.map(_.toString)
      relocated <- MaintenanceWiring
        .relocate(
          runtime,
          relocationSettings,
          if context.platform == SystemContext.Platform.MacOs then Relocation.Mode.MacOs else Relocation.Mode.Portable
        )
        .left
        .map(_.toString)
      _ = relocated.foreach(report =>
        Logger.root.info(
          s"Postgres relocation: ${report.files.shown} files, ${report.signed.shown} signed, ${report.tooLong.shown} paths too long"
        )
      )
      clusterSettings <- ClusterConfig.settings(layers.resolved).left.map(_.sentence)
      converterSettings = runtime.fold(ocr.converter.settings)(local => ocr.converter.settings.at(local.url))
      originalFiles <- Files
        .mount(Location.IngestOriginals, runtime.fold(ingest.converter.spoolDir)(_.data / Key("uploads")))
        .left
        .map(_.toString)
      acquiredFiles <- Files.mount(Location.Spool, ingest.acquire.spoolDir.orElse(fallbackSpool)).left.map(_.toString)
      originals = StoredOriginals(originals = originalFiles, acquired = acquiredFiles)
      shown <- LibraryConfig.pages(layers.resolved).left.map(_.toString)
      logConf <- LogConfig.settings(layers.resolved).left.map(_.toString)
      dataHome = runtimeConfig.dataDir.orElse(fallbackData)
      installHome = runtimeConfig.home.orElse(fallbackHome)
      recording = logConf.recording(dataHome / Key("logs/structured"))
      logFiles <- Files.mount(Location.Logs, recording.dir).left.map(_.toString)
      agentRuntimes <- ConfigReader[Root]
        .from(layers.resolved.getValue("histmersion.agents.runtimes.dir"))
        .left
        .map(_.toString)
      agentsAtStart <- GenerationConfig.atStart(layers.resolved).left.map(_.toString)
      codexHome <- ConfigReader[Root]
        .from(layers.resolved.getValue("histmersion.agents.providers.codex.home"))
        .map(_.expandedAt(serverHome))
        .left
        .map(_.toString)
      cacheRoot <- ConfigReader[Root]
        .from(
          ConfigValueFactory.fromAnyRef(
            s"${GazetteerMounts.cacheHome(environment, userHome)}/histmersion"
          )
        )
        .left
        .map(_.toString)
      gazetteerRoots <- GazetteerMounts
        .roots(
          environment,
          userHome = userHome,
          dataDir = dataHome.shown,
          placesConf
        )
        .left
        .map(_.toString)
      installedRoots = InstalledStores.Roots(
        data = dataHome,
        bundle = runtime.map(_.home),
        agents = agentRuntimes,
        codex = codexHome
      )
      gazetteerTargets = gazetteerRoots.targets(dataHome)
      holder = Instance.Holder("histmersion-server")
    yield cluster(context, runtime, clusterSettings, database).supervised(Database.open(database, holder) { opened =>
      opened.holding {
        val logIds = Ids(clock, SecureRandom())
        val journal = JournalFiles(logFiles)
        val logService = LogService(opened.transactor, PostgresLogRepository(), journal, clock, logIds)
        val inbox = LogInbox(recording, clock, logIds)
        val logWriter = LogWriter(inbox, logService, journal, recording, clock)
        val tracing = Tracing(logIds)
        val transactor = TracedTransactor(opened.transactor, tracing)
        val log = ServerLog(logService, logWriter, inbox, tracing, recording, clock, logConf.limits)
        def sourcesOf(origin: Id[Origin], articles: ArticleService): SourceService = SourceService(
          transactor = transactor,
          repository = PostgresSourceRepository(
            Some(
              PostgresGazetteerRepository() -> GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
            )
          ),
          site = SourceService.Site(
            clock = clock,
            passages = library.limits,
            fullText = library.fullTextChars,
            chunk = library.chunkChars,
            mentions = ArticleMentioning(articles),
            ids = Ids(clock, SecureRandom()),
            origin = origin
          ),
          referrers = Source.Referrer.Registry(
            Vector(
              AttestationSourceReferrer(PostgresAttestationSourceReferences()),
              MediaReferrer(PostgresMediaReferences(), clock),
              ResearchReferrer(PostgresArticleRepository(), clock),
              EventSourceReferrer(PostgresEventSourceReferences()),
              AutomationSourceReferrer(
                GoalService.References(PostgresGoalRepository()),
                QueueService
                  .Worklog(PostgresQueueRepository(), Carried.Site(clock, Ids(clock, SecureRandom()), origin)),
                clock
              )
            )
          )
        )
        SpanCorrecting
          .ahead(start, opened.transactor, inbox, logWriter, Trace.minted(logIds, None))
          .flatMap(_ => opened.migrate())
          .flatMap(schema =>
            OriginService(transactor, PostgresOriginRepository()).here().map(origin => (schema, origin))
          )
          .flatMap((schema, origin) =>
            val articles = ArticleService(transactor, PostgresArticleRepository())
            val sources = IdentitySources(
              sourcesOf(origin.id, articles),
              IdentityExchange(transactor, PostgresIdentityExchange()),
              opened.transactor,
              OriginService(transactor, PostgresOriginRepository()),
              clock
            )
            val events = EventService(
              transactor,
              PostgresEventRepository(
                catalogues = Vector.empty,
                linksKm = EventService.Tolerance.Km(0.0),
                linksYears = EventService.Tolerance.Years(0L),
                nearFindingsLimit = EventService.Limit(0),
                leadsKm = EventService.Tolerance.Km(0.0),
                leadsYears = EventService.Tolerance.Years(0L)
              ),
              LibraryEventSources.postgres(transactor),
              Vector.empty,
              GeometryCodec(),
              clock
            )
            val pictures =
              IdentityService(transactor, IdentityStore(), RecordService(transactor, PostgresRecordRepository()))
            PersonalOwners
              .of(
                Vector(
                  PersonalOwners.Targets
                    .owned(Vector(GoalReferable(GoalService(transactor, PostgresGoalRepository()))), Vector.empty),
                  PersonalOwners.Targets.owned(
                    Vector(Event.Referable(events, EventReading(Authorizer(ServerPolicy(roles, systemRoles))))),
                    Vector.empty
                  ),
                  PersonalOwners.Targets.referable(PictureReferable(pictures)),
                  PersonalOwners.Targets.owned(Vector(Source.Referable(sources)), Vector(Source.Readable(sources))),
                  PersonalOwners.Targets.owned(Vector(ArticleReferable(articles)), Vector(ArticleReadable(articles)))
                ),
                RecordService(transactor, PostgresRecordRepository())
              )
              .map(owners => (schema, origin, owners, sources, articles))
          ) match
          case Left(problems) if SpanCorrecting.ended(problems) => ServerExit.Stopped
          case Left(problems)                                   =>
            Logger.root.error(
              s"the database could not be migrated, names no origin, or an item kind has two owners: ${problems.toString}"
            )
            ServerExit.Failed
          case Right((schema, origin, owners, sources, articles)) =>
            opened.queryAccess { reader =>
              val held = summon[Database.Held]
              Http.open(client) {
                val hot =
                  for
                    listLimit <- PersonalComposition.listLimit(graph)
                    noteLength <- PersonalComposition.noteLength(graph)
                    mcpLimits <- UtilComposition.mcpLimits(graph)
                    agentStateLimits <- RunsComposition.agentStateLimits(graph)
                    approvalSettings <- RunsComposition.approvalSettings(graph)
                    agentGeneration <- RunsComposition.agentGeneration(graph)
                    toolResultCaps <- RunsComposition.toolResultCaps(graph)
                    codexRetention <- RunsComposition.codexRetention(graph)
                    spendingSettings <- Composition.spendingSettings(graph)
                    modelDefaults <- Composition.modelDefaults(graph)
                    planSettings <- Composition.planSettings(graph)
                    planProbe <- Composition.planProbe(graph)
                    stepLimits <- Composition.stepLimits(graph)
                    tokenGrace <- RunsComposition.runTokenGrace(graph)
                    runSupervision <- RunsComposition.runSupervision(graph)
                    runWatchdog <- RunsComposition.runWatchdog(graph)
                    runReading <- RunsComposition.runReading(graph)
                    currencySettings <- LibraryComposition.currencySettings(graph)
                    seedSettings <- LibraryComposition.seedSettings(graph)
                    promptDirectories <- RunsComposition.promptDirectories(graph)
                    goalPlanning <- Composition.goalPlanningInputs(graph)
                    autoEnrichSettings <- LibraryComposition.autoEnrichSettings(graph)
                    enrichment <- Composition.enrichmentInputs(graph)
                    acquisitionPlan <- Composition.acquisitionInputs(graph)
                    researchWorkflows <- Composition.researchWorkflowInputs(graph)
                    runDocuments <- RunsComposition.runDocuments(graph)
                    modelSpending = ModelSpending(
                      spendingSettings,
                      modelDefaults,
                      planSettings,
                      planProbe,
                      stepLimits,
                      PostgresModelSettingsRepository(),
                      PlanPoolService(opened.transactor, PostgresPlanPoolRepository()),
                      ModelCooldownService(opened.transactor, PostgresModelCooldownRepository()),
                      PostgresSpendHistory(),
                      opened.transactor,
                      clock,
                      tokenGrace
                    )
                    modelAdmissions <- modelSpending.admissions
                    storageLimits <- UtilComposition.storageLimits(graph)
                    storageBudgets <- UtilComposition.storageBudgets(graph)
                    plugins <- PluginBoot(loader, pluginHost, environment, clock, Ids(clock, SecureRandom()))
                      .node(graph)
                    coreLimits <- CoreBudgetBoot.limits(graph)
                    verdicts <- LibraryComposition.verdictSettings(graph)
                    recheckSettings <- LibraryComposition.recheckSettings(graph)
                    recheckSchedule <- LibraryComposition.recheckSchedule(graph)
                    decisionModes <- LibraryComposition.decisionModes(graph)
                    sweepSettings <- LibraryComposition.sweepSettings(graph)
                    candidateLimits <- LibraryComposition.candidateLimits(graph)
                    acquirePolicy <- LibraryComposition.acquirePolicy(graph)
                    fetchSettings <- LibraryComposition.fetchSettings(graph)
                    eventComponents <- EventComponents.live(graph, LibraryEventSources.paging)(
                      EventComponents.postgres(
                        opened.transactor,
                        clock,
                        LibraryEventSources.postgres(opened.transactor)
                      )
                    )
                    mapTiles <- MapTilesComponents.live(graph, opened.transactor)
                    imageSettings <- MediaComposition.imageSettings(graph)
                    backupSettings <- BackupWiring.nodes(
                      graph,
                      runtime.map(local =>
                        BackupsConfig
                          .Defaults(directory = local.data / Key("backups"), tools = local.home / Key("pg/bin"))
                      )
                    )
                    maintenanceSettings <- MaintenanceWiring.nodes(graph)
                    bundleSettings <- BundleWiring.nodes(graph)
                    coverSettings <- MediaComposition.coverSettings(graph)
                    illustrationRules <- MediaComposition.illustrationSettings(graph)
                    openLibrarySettings <- MediaComposition.openLibrarySettings(graph)
                    mergeSettings <- BundleWiring.mergeNodes(graph)
                    cardSettings <- MediaComposition.cardSettings(graph)
                    mediaImportSettings <- MediaComposition.mediaImportSettings(graph)
                    mediaLicences <- MediaComposition.mediaLicenceSettings(graph)
                    historySettings <- MergeWiring.nodes(graph)
                    mergeWait <- MergeWiring.waitNodes(graph)
                  yield (
                    listLimit,
                    noteLength,
                    (
                      mcpLimits,
                      agentStateLimits,
                      approvalSettings,
                      agentGeneration,
                      toolResultCaps,
                      codexRetention,
                      (
                        modelSpending,
                        modelAdmissions,
                        runSupervision,
                        runWatchdog,
                        runReading,
                        currencySettings,
                        seedSettings,
                        goalPlanning,
                        autoEnrichSettings,
                        enrichment,
                        acquisitionPlan,
                        researchWorkflows,
                        promptDirectories,
                        runDocuments
                      )
                    ),
                    (storageLimits, storageBudgets),
                    plugins,
                    coreLimits,
                    verdicts,
                    recheckSettings,
                    recheckSchedule,
                    decisionModes,
                    sweepSettings,
                    candidateLimits,
                    acquirePolicy,
                    fetchSettings,
                    eventComponents,
                    mapTiles,
                    imageSettings,
                    backupSettings,
                    maintenanceSettings,
                    bundleSettings,
                    (
                      coverSettings,
                      illustrationRules,
                      openLibrarySettings,
                      cardSettings,
                      mediaImportSettings,
                      mediaLicences
                    ),
                    (mergeSettings, historySettings, mergeWait)
                  )
                hot match
                  case Left(problems) =>
                    Logger.root.error(s"the hot settings could not be built: ${problems.toString}")
                    ServerExit.Failed
                  case Right(
                        (
                          listLimit,
                          noteLength,
                          (
                            mcpLimits,
                            agentStateLimits,
                            approvalSettings,
                            agentGeneration,
                            toolResultCaps,
                            codexRetention,
                            (
                              modelSpending,
                              modelAdmissions,
                              runSupervision,
                              runWatchdog,
                              runReading,
                              currencySettings,
                              seedSettings,
                              goalPlanning,
                              autoEnrichSettings,
                              enrichment,
                              acquisitionPlan,
                              researchWorkflows,
                              promptDirectories,
                              runDocuments
                            )
                          ),
                          (storageLimits, storageBudgets),
                          plugins,
                          coreLimits,
                          verdicts,
                          recheckSettings,
                          recheckSchedule,
                          decisionModes,
                          sweepSettings,
                          candidateLimits,
                          acquirePolicy,
                          fetchSettings,
                          eventComponents,
                          mapTiles,
                          imageSettings,
                          backupSettings,
                          maintenanceSettings,
                          bundleSettings,
                          (
                            coverSettings,
                            illustrationRules,
                            openLibrarySettings,
                            cardSettings,
                            mediaImportSettings,
                            mediaLicences
                          ),
                          (mergeSettings, historySettings, mergeWait)
                        )
                      ) =>
                    GazetteerMounts.of(
                      environment,
                      userHome = userHome,
                      dataRoot,
                      dataDir = dataHome.shown,
                      placesConf
                    ) match
                      case Left(problems) =>
                        Logger.root.error(s"the gazetteer's folders cannot be mounted: ${problems.toString}")
                        ServerExit.Failed
                      case Right(gazetteerFiles) => {
                        BasemapMounts.at(basemapRoot) match
                          case Left(problems) =>
                            Logger.root.error(s"the basemap's cache dir cannot be mounted: ${problems.toString}")
                            ServerExit.Failed
                          case Right(basemapStore) => {
                            val basemapDir =
                              BasemapMounts.dirOf(environment, userHome, basemapConf)
                            val basemapGrants = Grants(
                              hosts = basemapConf.fetchHosts.map(host => Url.Host.lift.carried(host)),
                              roots = Vector.empty,
                              tools = Vector.empty,
                              extensions = Vector.empty
                            )
                            def basemapDemand(conf: Option[BasemapConfig.OnDemand]): Option[BasemapService.Demand] =
                              conf.map(value =>
                                BasemapService.Demand(
                                  if value.enabled.enabled then BasemapService.Demand.Enabled.Enabled
                                  else BasemapService.Demand.Enabled.Disabled,
                                  Basemap.Zoom.lift.carried(value.maxZoom),
                                  BasemapService.Demand.Bytes.lift.carried(value.cacheGb.bytes),
                                  BasemapService.Demand.Seconds.lift.carried(value.retryAfterSeconds),
                                  BasemapService.Demand.Rate.lift.carried(value.requestsPerSecond),
                                  BasemapService.Demand.Concurrency.lift.carried(value.concurrency)
                                )
                              )
                            def seaDownload(gap: BasemapService.Etopo.Gap): BasemapService.Etopo = BasemapService.Etopo(
                              gap = gap,
                              tiles = BasemapService.Etopo.Tiles.lift.carried(basemapConf.bathymetry.maxTiles),
                              estimate =
                                BasemapService.Etopo.Bytes.lift.carried(basemapConf.bathymetry.estimatedTileBytes),
                              minimumFree = BasemapService.Etopo.Bytes.lift.carried(basemapConf.minFreeGb.bytes)
                            )
                            val sea = basemapConf.bathymetry.source match
                              case BasemapConfig.BathymetryLayer.Source.Etopo1 =>
                                BasemapService.LayerSource(
                                  Basemap.Layer.Bathymetry,
                                  basemapConf.bathymetry.url,
                                  Basemap.Text.lift.carried(basemapConf.bathymetry.attribution),
                                  maximum = Some(Basemap.Zoom.lift.carried(basemapConf.bathymetry.maxZoom)),
                                  demand = basemapDemand(basemapConf.bathymetry.onDemand),
                                  acquisition = BasemapService.Acquisition.Etopo(
                                    seaDownload(
                                      BasemapService.Etopo.Gap.lift.carried(basemapConf.bathymetry.requestGapMs)
                                    )
                                  )
                                )
                              case BasemapConfig.BathymetryLayer.Source.Gebco =>
                                BasemapService.LayerSource(
                                  Basemap.Layer.Bathymetry,
                                  basemapConf.bathymetry.url,
                                  Basemap.Text.lift.carried(basemapConf.bathymetry.gebco.attribution),
                                  outsideAttribution =
                                    Some(Basemap.Text.lift.carried(basemapConf.bathymetry.attribution)),
                                  maximum = Some(Basemap.Zoom.lift.carried(basemapConf.bathymetry.gebco.maxZoom)),
                                  demand = basemapDemand(basemapConf.bathymetry.onDemand),
                                  acquisition = BasemapService.Acquisition.Gebco(
                                    BasemapService.Gebco(
                                      url = basemapConf.bathymetry.gebco.url,
                                      degrees = BasemapService.Gebco.Degrees.lift
                                        .carried(basemapConf.bathymetry.gebco.tileDegrees),
                                      headers =
                                        PmTiles.ByteCount.lift.carried(basemapConf.bathymetry.gebco.headerBytes),
                                      rows =
                                        BasemapService.Gebco.Rows.lift.carried(basemapConf.bathymetry.gebco.maxRows),
                                      grids =
                                        BasemapService.Gebco.Grids.lift.carried(basemapConf.bathymetry.gebco.maxGrids),
                                      pixels = BasemapService.Gebco.Pixels.lift.carried(basemapConf.sampling.maxPixels),
                                      cacheBytes = BasemapService.Etopo.Bytes.lift
                                        .carried(basemapConf.bathymetry.gebco.rowCacheMb.bytes),
                                      download =
                                        seaDownload(BasemapService.Etopo.Gap.lift.carried(basemapConf.requestGapMs))
                                    )
                                  )
                                )
                            val basemapSite = BasemapService.Site(
                              dir = Basemap.Status.Dir.lift.carried(ServerText.lifted(basemapDir)),
                              bbox = Basemap.Status.Bbox.lift.carried(basemapConf.bbox),
                              fetchCommand = Basemap.Status.FetchCommand.lift
                                .carried(ServerText.lifted("histmersion basemap fetch")),
                              mapMaxZoom = Basemap.Status.MapMaxZoom.lift.carried(basemapConf.mapMaxZoom),
                              tileCacheSeconds =
                                BasemapService.TileCacheSeconds.lift.carried(basemapConf.tileCacheSeconds),
                              language = Basemap.Language.lift.carried(basemapConf.labels.language),
                              terrainDetailZoom = basemapConf.terrain.onDemand
                                .map(settings => Basemap.Zoom.lift.carried(settings.maxZoom))
                                .getOrElse(Basemap.Zoom(12)),
                              focusRegions = basemapConf.terrain.focusRegions.flatMap(spec =>
                                Basemap.Focus.region(Basemap.Text.lift.carried(spec)).toOption
                              ),
                              sources = Vector(
                                BasemapService.LayerSource(
                                  Basemap.Layer.Vector,
                                  basemapConf.vector.url,
                                  Basemap.Text.lift.carried(basemapConf.vector.attribution),
                                  Some(
                                    BasemapService.Listing(
                                      basemapConf.vector.buildsUrl,
                                      Basemap.Text.lift.carried(basemapConf.vector.build)
                                    )
                                  ),
                                  maximum = Some(Basemap.Zoom.lift.carried(basemapConf.vector.maxZoom)),
                                  demand = basemapDemand(basemapConf.vector.onDemand),
                                  drop = Some(Basemap.VectorDrop.lift.carried(basemapConf.vector.drop))
                                ),
                                BasemapService.LayerSource(
                                  Basemap.Layer.Terrain,
                                  basemapConf.terrain.url,
                                  Basemap.Text.lift.carried(basemapConf.terrain.attribution),
                                  maximum = Some(Basemap.Zoom.lift.carried(basemapConf.terrain.maxZoom)),
                                  demand = basemapDemand(basemapConf.terrain.onDemand)
                                ),
                                BasemapService.LayerSource(
                                  Basemap.Layer.Labels,
                                  basemapConf.labels.url,
                                  Basemap.Text.lift.carried(basemapConf.labels.attribution),
                                  maximum = Some(Basemap.Zoom.lift.carried(basemapConf.labels.maxZoom)),
                                  acquisition = BasemapService.Acquisition.PhysicalNames(
                                    BasemapService.Names(
                                      files = basemapConf.labels.files.map(BasemapService.Names.File.lift.carried(_)),
                                      features =
                                        BasemapService.Names.Features.lift.carried(basemapConf.labels.maxFeatures),
                                      tiles = BasemapService.Names.Tiles.lift.carried(basemapConf.labels.maxTiles),
                                      bytes = BasemapService.Names.Bytes.lift
                                        .carried(basemapConf.labels.maxGeneratedMb.bytes),
                                      estimate =
                                        BasemapService.Names.Bytes.lift.carried(basemapConf.labels.estimatedBytes)
                                    )
                                  )
                                ),
                                sea
                              )
                            )
                            val quotas =
                              UpstreamQuotaService(transactor, PostgresUpstreamQuotaRepository(), clock)
                            val budgets = CoreBudget.Lender(quotas, coreLimits, clock, Serial.Pause.waiting)
                            val jobs =
                              JobService(transactor, PostgresJobRepository(), clock, Ids(clock, SecureRandom()))
                            val converter = HttpConversion(
                              summon[Http],
                              converterSettings,
                              Ids(clock, SecureRandom()),
                              HttpConversion.Figures(Live.fixed(media.limits.assetBytes), FigureHeader)
                            )
                            val ingestQueue =
                              Ingest.Queue(
                                sources,
                                originals,
                                jobs,
                                AcquisitionItems(QueueItemService(transactor, PostgresQueueItemRepository())),
                                ingest.limits.uploadBytes,
                                details = StoredIngest
                              )
                            val worklist = WorklistService(transactor, PostgresWorklistRepository(), clock)
                            val mediaSite = AssetService.Site(clock, Ids(clock, SecureRandom()), origin.id)
                            val convertedAssets = AssetService(
                              opened.transactor,
                              AssetRepo(),
                              PostgresSourceFacts(PostgresSourceRepository()),
                              mediaSite
                            )
                            val worker = Worker(
                              ingestQueue,
                              sources,
                              originals,
                              jobs,
                              converter,
                              Fulfilment(sources, worklist),
                              admission = opened.workers,
                              publication = Some(ConversionService(opened.transactor, sources, convertedAssets))
                            )
                            val converterHealth = ConverterSupervisor.Latest()
                            val supervisor: ConverterSupervisor = runtime match
                              case None        => ConverterSupervisor.none
                              case Some(local) =>
                                ConverterSupervisor
                                  .create(
                                    local,
                                    processes,
                                    new ConverterSupervisor.Probe:
                                      def health: Either[Problems, Unit] = converter.health
                                    ,
                                    new ConverterSupervisor.Reporter:
                                      def record(event: ConverterSupervisor.Event): Unit = event match
                                        case ConverterSupervisor.Event.Missing =>
                                          Logger.root.warn("no converter in the bundle; OCR ingest is unavailable")
                                        case reported @ ConverterSupervisor.Event.Health(result) =>
                                          converterHealth.record(result)
                                          if result.isLeft then Logger.root.info(s"converter: ${reported.toString}")
                                        case other => Logger.root.info(s"converter: ${other.toString}"),
                                    Duration.ofMillis(
                                      layers.resolved.getLong("histmersion.converter.health-cache-ms").max(1L)
                                    )
                                  )
                                  .fold(
                                    problems =>
                                      throw IllegalStateException(
                                        s"converter supervision unavailable: ${problems.toString}"
                                      ),
                                    identity
                                  )
                            val settings =
                              LayeredSettings(layers, catalogue, stored, DeclaredPluginSettings(plugins, loader))
                            val underService =
                              environment.get("XPC_SERVICE_NAME").exists(_.contains("histmersion")) ||
                                environment.contains("INVOCATION_ID")
                            val stop =
                              ServerStop(
                                if underService then Page.Restart.Restartable else Page.Restart.Manual,
                                restartCode
                              )
                            val scholarly = HttpScholarly(summon[Http], scholarlySettings)
                            val assessments =
                              AssessmentService(transactor, PostgresAssessmentRepository(), clock)
                            val fetching = ChainFetching(
                              Guarded(pluginHost.callSeconds.period, clock, ProviderCalled.Journal.none),
                              PluginBoot.Logged,
                              HostDownload(summon[Http], fetchChain.largest),
                              budgets,
                              plugins,
                              fetchSettings
                            )
                            val passageSource = PostgresPassageSource(PostgresSourceRepository(), clock)
                            val eventsSettings = eventComponents.current.settings
                            val linkSettings: Live[EventLinkService.Settings] = new Live[EventLinkService.Settings]:
                              def current: EventLinkService.Settings =
                                val links = eventComponents.current.settings.links
                                EventLinkService.Settings(
                                  weights = EventMatcher.Weights(
                                    km = EventMatcher.Weights.Km.lift.carried(links.km),
                                    years = EventMatcher.Weights.Years.lift.carried(links.years),
                                    name = EventMatcher.Weights.Name.lift.carried(links.nameWeight),
                                    finding = EventMatcher.Weights.Finding.lift.carried(links.findingWeight),
                                    minScore = EventMatcher.Weights.MinScore.lift.carried(links.minScore),
                                    minNameChars = EventMatcher.Weights.MinNameChars.lift.carried(links.minNameChars),
                                    maxCandidates =
                                      EventMatcher.Weights.MaxCandidates.lift.carried(links.maxCandidates),
                                    sourcesPerName =
                                      EventMatcher.Weights.SourcesPerName.lift.carried(links.sourcesPerName),
                                    nearFindingsLimit =
                                      EventMatcher.Weights.NearFindingsLimit.lift.carried(links.nearFindings)
                                  ),
                                  passageTimeoutMs = Passage.Source.Search.TimeoutMs.lift.carried(library.limits.time)
                                )
                            val evidenceEvents = EventComponents.repository(eventsSettings)
                            val eventLinksService = EventLinkService(
                              transactor = opened.transactor,
                              repository =
                                PostgresEventLinkRepository(EventReadService(opened.transactor, evidenceEvents)),
                              sources = passageSource,
                              settings = linkSettings,
                              attestations = PostgresAttestationRepository(),
                              filter = LibraryEventSources.postgres(opened.transactor)
                            )
                            val backups = BackupWiring.live(backupSettings, database, environment.get("PATH"), clock)
                            val retainedHome = CodexHome(
                              HeldHomes.Home(
                                Location.CodexSessions,
                                codexHome.orElse(agentRuntimes.orElse(dataHome / Key("agents")) / Key("codex/home"))
                              ),
                              codexRetention,
                              CodexHome.Launcher.host,
                              clock,
                              pass => Logger.root.info(s"codex home retention: ${pass.summary.shown}")
                            )
                            val relinkRecord: RelinkRecord^ =
                              Files.existing(Location.Install, installHome / Key("bin")) match
                                case Right(bin) => StoredRelinkRecord(bin)
                                case Left(_)    => RelinkRecord.InMemory(None)
                            lazy val composed: Composition = Composition(
                              dataPart = DataComposition(
                                researching = ResearchComposition(
                                  library = LibraryComposition(
                                    media = MediaComposition(
                                      catalogue = CatalogueComposition(
                                        agents = AgentsComposition(
                                          contributed = new AgentsComposition.Contributed:
                                            def approvalEffects: Vector[ApprovalEffect.Transactional] =
                                              composed.approvalEffects
                                            def managerKinds: Vector[ManagerKindDefinition] = composed.managerKinds
                                            def objectives: Vector[ObjectiveProgress] = composed.objectives
                                            def offered: Vector[ToolName] = composed.offered
                                            def flows: Vector[Flow] = composed.flows
                                            def sites: Vector[Flow.Sited] = composed.sites
                                            def goalTitles: GoalsFile.Titles = composed.goalTitles
                                            def goalLimits: GoalControllers.Limits = composed.goalLimits
                                          ,
                                          runs = RunsComposition(
                                            util = UtilComposition(
                                              settings = settings,
                                              authentication = ServerAuthentication(
                                                access,
                                                SessionKey.random(SecureRandom(), clock, sessionLifetime)
                                              ),
                                              roles = roles,
                                              systemRoles = systemRoles,
                                              info = Info(Info.Name("Histmersion"), Info.Version("next")),
                                              build = About.Build(
                                                version = Info.Version("next"),
                                                gitCommit = bundled.commit,
                                                commitDate = bundled.commitDate,
                                                dirty = About.Build.Dirty(literal = false),
                                                licence = Some(About.Build.Licence("AGPL-3.0-or-later")),
                                                sourceUrl = Some(source)
                                              ),
                                              schema = schema,
                                              jobs = jobs,
                                              credits = Credits(dataConf.credits.map(_.defined)),
                                              relinkRecord = relinkRecord,
                                              storageReports = FileStorageReports(
                                                DataComposition.dataRegistry,
                                                InstalledStores.served(
                                                  InstalledStores.Served(
                                                    backups = backupSettings.backups.current.directory,
                                                    originals =
                                                      runtime.fold(ingest.converter.spoolDir)(_.data / Key("uploads")),
                                                    spool = ingest.acquire.spoolDir.orElse(fallbackSpool),
                                                    bundles = bundleSettings.current.directory,
                                                    basemap = basemapRoot,
                                                    logs = runtime.fold(dataHome)(_.data) / Key("logs"),
                                                    corpus = ingest.corpus.dir.specified,
                                                    roots = installedRoots,
                                                    gazetteer = gazetteerTargets
                                                  )
                                                ),
                                                StorageReports
                                                  .Discovery(caches = Some(cacheRoot), data = Some(dataHome)),
                                                storageLimits,
                                                clock,
                                                context.volumes
                                              ),
                                              storageBudgets = storageBudgets,
                                              physicalStats = opened.maintenance,
                                              ui = ui,
                                              webBuild = build,
                                              basemap = BasemapService(
                                                basemapStore,
                                                new HttpBasemapFetch(
                                                  summon[Http^],
                                                  basemapGrants,
                                                  Response.Largest.lift.carried(basemapConf.maxRequestMb.bytes),
                                                  clock,
                                                  PmTiles.ByteCount.lift.carried(client.streaming.chunkBytes),
                                                  minimumFree =
                                                    BasemapStore.Bytes.lift.carried(basemapConf.minFreeGb.bytes),
                                                  timeout = Some(basemapConf.timeoutSeconds),
                                                  retries = BasemapRetry.Retries.lift.carried(basemapConf.retries),
                                                  gap = HttpBasemapFetch.Gap.lift.carried(basemapConf.requestGapMs),
                                                  overfetch =
                                                    BasemapService.Overfetch.lift.carried(basemapConf.overfetch)
                                                ),
                                                basemapSite,
                                                RasterTerrainSampler(
                                                  TerrainSampler.Limits(
                                                    bytes =
                                                      TerrainSampler.Bytes.lift.carried(basemapConf.maxRequestMb.bytes),
                                                    pixels = TerrainSampler.Pixels.lift
                                                      .carried(basemapConf.sampling.maxPixels),
                                                    decoded = TerrainSampler.Decoded.lift
                                                      .carried(basemapConf.sampling.decodedCacheEntries),
                                                    rendered = TerrainSampler.Rendered.lift
                                                      .carried(basemapConf.sampling.renderedCacheEntries),
                                                    maximumDepth = TerrainSampler.Depth.lift.carried(
                                                      basemapConf.sampling.ancestorLevels
                                                    )
                                                  )
                                                )
                                              ),
                                              basemapSite = basemapSite,
                                              clock = clock,
                                              listLimit = listLimit,
                                              jobLimits = Job.Limits(standard = jobPage, most = jobMost),
                                              fetchOrder = new Live[Vector[Registry.Id]]:
                                                def current: Vector[Registry.Id] = fetchSettings.current.order
                                              ,
                                              runGraph = Some(graph),
                                              pageTheme = UtilComposition
                                                .pageTheme(graph)
                                                .fold(
                                                  problems =>
                                                    Logger.root
                                                      .error(s"the page theme is not live: ${problems.toString}")
                                                    Live.fixed(PageTheme.System)
                                                  ,
                                                  identity
                                                ),
                                              mcpLimits = mcpLimits,
                                              corpus = ingest.corpus.dir.specified,
                                              agentHomes = agentRuntimes.orElse(dataHome / Key("agents")),
                                              reloading = Reloading(graph, settings, reload.drain),
                                              restarter = stop,
                                              plugins = plugins,
                                              pluginHttp = summon[Http],
                                              pluginGuard = Guarded(
                                                pluginHost.callSeconds.period,
                                                clock,
                                                ProviderCalled.Journal.none
                                              ),
                                              upstreamBudgets = budgets,
                                              ids = Ids(clock, SecureRandom()),
                                              origin = origin.id,
                                              log = log,
                                              answers = ServerAnswers(),
                                              converterSupervisor = supervisor,
                                              converterHealth = converterHealth
                                            ),
                                            decisionModes = decisionModes,
                                            runStorage = Some(
                                              RunStorage
                                                .postgres(
                                                  opened.transactor,
                                                  clock,
                                                  Ids(clock, SecureRandom()),
                                                  runDocuments
                                                )
                                            ),
                                            runSupervision = Some(runSupervision),
                                            runWatchdog = Some(runWatchdog),
                                            runReading = Some(runReading),
                                            promptDirectories = promptDirectories,
                                            agentStates =
                                              AgentStateService(transactor, PostgresAgentStateRepository(), clock),
                                            approvals = ApprovalService(
                                              transactor,
                                              transactor,
                                              PostgresApprovalRepository(),
                                              clock
                                            ),
                                            approvalProposals = StoredProposals(),
                                            approvalSettings = approvalSettings,
                                            agentStateLimits = agentStateLimits,
                                            agentGeneration = agentGeneration,
                                            agentsAtStart = agentsAtStart,
                                            runTokens = RunTokens(clock, SecureRandom(), SharedState(Vector.empty)),
                                            toolResultCaps = toolResultCaps
                                          ),
                                          clock = clock,
                                          openWork = domain.automation.subjects.OpenWorkService(
                                            opened.transactor,
                                            domain.automation.subjects.PostgresOpenWorkRepository()
                                          ),
                                          subjects = SubjectService(opened.transactor, PostgresSubjectRepository()),
                                          activityLimits =
                                            Timeline.Limits(standard = activityPage, most = activityMost),
                                          modelListening = Serving.listening(
                                            layers.resolved.getStringList("histmersion.server.host").asScala.toVector
                                          ),
                                          modelSpending = Some(modelSpending),
                                          modelAdmissions = Some(modelAdmissions),
                                          managerStore = Some(
                                            ManagerService(
                                              opened.transactor,
                                              PostgresManagerRepository(),
                                              ManagerService.Goals.over(
                                                GoalService(opened.transactor, PostgresGoalRepository())
                                              ),
                                              clock
                                            )
                                          ),
                                          scheduleStore = Some(
                                            ScheduleService(
                                              opened.transactor,
                                              opened.transactor,
                                              PostgresScheduleRepository(),
                                              ManagerService(
                                                opened.transactor,
                                                PostgresManagerRepository(),
                                                ManagerService.Goals.over(
                                                  GoalService(opened.transactor, PostgresGoalRepository())
                                                ),
                                                clock
                                              ),
                                              clock
                                            )
                                          ),
                                          managersSettings = ManagersConfig.settings(layers.resolved).toOption,
                                          focusStore = Some(
                                            FocusService(
                                              opened.transactor,
                                              opened.transactor,
                                              PostgresFocusRepository(),
                                              GoalService(opened.transactor, PostgresGoalRepository()),
                                              QueueService(
                                                opened.transactor,
                                                PostgresQueueRepository(),
                                                Carried.Site(clock, Ids(clock, SecureRandom()), origin.id)
                                              ),
                                              clock
                                            )
                                          ),
                                          schedulerStore = Some(
                                            SchedulerService
                                              .store(opened.transactor, PostgresSchedulerRepository(), clock)
                                          ),
                                          schedulerSettings = SchedulerConfig.read(layers.resolved).toOption,
                                          schedulerPoolCaps = SchedulerConfig.poolCaps(layers.resolved).toOption,
                                          focusSettings = FocusConfig.settings(layers.resolved).toOption,
                                          autopilotStore = Some(
                                            AutopilotService(opened.transactor, PostgresAutopilotRepository(), clock)
                                          ),
                                          autopilotSettings = AutopilotConfig.settings(layers.resolved).toOption,
                                          autoApprovalSettings = AutoApprovalsConfig.settings(layers.resolved).toOption,
                                          autopilotUpkeep = AutopilotConfig.upkeep(layers.resolved).toOption,
                                          modelRuntimes = pluginHost.runtimes.map(bounds =>
                                            PluginModelClients.Runtimes(
                                              launcher = processes,
                                              trees = agentRuntimes.orElse(dataHome / Key("agents")),
                                              home = serverHome,
                                              bounds = GrantedAiRun
                                                .Bounds(
                                                  bounds.output,
                                                  bounds.diagnostics,
                                                  drain = bounds.drain,
                                                  grace = bounds.grace,
                                                  inherited = bounds.inherit
                                                ),
                                              codex = retainedHome
                                            )
                                          ),
                                          queues = QueueService(
                                            transactor,
                                            PostgresQueueRepository(),
                                            Carried.Site(clock, Ids(clock, SecureRandom()), origin.id)
                                          ),
                                          goals = GoalService(transactor, PostgresGoalRepository()),
                                          goalRecords = GoalRecordService(
                                            transactor,
                                            PostgresGoalRepository(),
                                            Carried.Site(clock, Ids(clock, SecureRandom()), origin.id)
                                          )
                                        ),
                                        clock = clock,
                                        findingPlacements = FindingPlacements(
                                          opened.transactor,
                                          PostgresGazetteerRepository(),
                                          Live.fixed(
                                            GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
                                          )
                                        ),
                                        periods = PeriodService(
                                          transactor,
                                          PostgresPeriodRepository(),
                                          PeriodService.Site(clock)
                                        ),
                                        periodsSources = PeriodsSources(
                                          seedDocument = () =>
                                            Files
                                              .mount(Location.DataDirectory, dataRoot)
                                              .flatMap(_.read(periodsConf.seedFile))
                                              .flatMap(content => document(content.text)),
                                          download =
                                            _ => Http.open(client)(http ?=> fetch(http)(periodsConf.periodoUrl)),
                                          collections = periodsConf.periodoCollections.map(id =>
                                            PeriodsOperations.Collection.lift.carried(id)
                                          )
                                        ),
                                        periodsBounds = PeriodoDataset
                                          .Bounds(minYear = periodsConf.minYear, maxYear = periodsConf.maxYear),
                                        places = PlaceService(
                                          transactor,
                                          PostgresPlaceRepository(
                                            placesConf.pointToleranceKm.transformInto[GazetteerService.ToleranceKm],
                                            shapes =
                                              ShapeCache(ShapeCache.Bytes.lift.carried(placesConf.shapeCacheBytes))
                                          ),
                                          PlaceService.Site(
                                            modernFrom = placesConf.modernFrom,
                                            candidates =
                                              Place.Search.Candidates.lift.carried(placesConf.searchCandidates)
                                          ),
                                          referrers = Referrers(Vector(PostgresPlaceSourceReferrer()))
                                        ),
                                        siteTypes = RefinementService(
                                          transactor,
                                          RefinementRepository()
                                        ),
                                        gazetteer = GazetteerService(
                                          transactor,
                                          PostgresGazetteerRepository(),
                                          GazetteerService.Site(
                                            placeholderMin =
                                              Geocode.PlaceholderMin.lift.carried(placesConf.geocodePlaceholderMin),
                                            openStartWindowYears = Gazetteer.WindowYears.lift
                                              .carried(placesConf.sources.openStartWindowYears),
                                            pointAreaKinds = pointAreaKinds,
                                            batch = GazetteerService.BatchSize.lift.carried(placesConf.sources.batch)
                                          )
                                        ),
                                        gazetteerFiles = gazetteerFiles,
                                        gazetteerLimits = GazetteerControllers.Limits(
                                          importBatch = GazetteerService.BatchSize.lift.carried(placesConf.importBatch),
                                          toleranceKm =
                                            GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
                                        ),
                                        gazetteerSettings = CatalogueJobs.Settings(
                                          batch = GazetteerService.BatchSize.lift.carried(placesConf.sources.batch),
                                          toleranceKm =
                                            GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm),
                                          pointAreaKinds = pointAreaKinds
                                        ),
                                        placesLimits = PlacesControllers.Limits(
                                          search = PlacesControllers.Limits.Search.lift.carried(placesConf.searchLimit),
                                          children =
                                            PlacesControllers.Limits.Children.lift.carried(placesConf.childrenLimit),
                                          tree = PlacesControllers.Limits.Tree.lift.carried(placesConf.treeLimit),
                                          treeDepth =
                                            PlacesControllers.Limits.TreeDepth.lift.carried(placesConf.treeDepth),
                                          geoMax = PlacesControllers.Limits.GeoMax.lift.carried(placesConf.geoMaxLimit),
                                          maxPage = maxPage
                                        ),
                                        placeScope =
                                          PlaceScopeService(opened.transactor, PostgresPlaceScopeRepository()),
                                        events = eventComponents.current.service,
                                        mapTiles = mapTiles,
                                        eventsLimits = eventComponents.current.limits,
                                        attestations = AttestationService(
                                          opened.transactor,
                                          PostgresAttestationRepository(),
                                          passageSource
                                        ),
                                        eventLinks = eventLinksService,
                                        eventJobs = EventJobs(
                                          store = EventImportService(
                                            transactor = opened.transactor,
                                            repository = PostgresEventImportRepository(evidenceEvents),
                                            geometry = GeometryCodec(),
                                            clock = clock
                                          ),
                                          catalogues = RegisteredCatalogues(
                                            plugins,
                                            Guarded(pluginHost.callSeconds.period, clock, ProviderCalled.Journal.none),
                                            summon[Http],
                                            clock,
                                            new Live[EventsConfig.Wikidata]:
                                              def current: EventsConfig.Wikidata =
                                                eventComponents.current.settings.wikidata
                                          ),
                                          links = eventLinksService,
                                          settings = new Live[EventJobs.Settings]:
                                            def current: EventJobs.Settings = eventComponents.current.jobs
                                          ,
                                          clock = clock
                                        ),
                                        liveEvents = Some(eventComponents),
                                        findingChecks =
                                          FindingCheckService(
                                            transactor,
                                            PostgresFindingCheckRepository(),
                                            PostgresGazetteerRepository(),
                                            FindingCheck.Settings(
                                              placeholderMin =
                                                Geocode.PlaceholderMin.lift.carried(placesConf.geocodePlaceholderMin),
                                              repairKm = FindingCheck.Km.lift.carried(placesConf.geocodeRepairKm),
                                              tolerance =
                                                GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
                                            ),
                                            clock
                                          ),
                                        placeChecks = PlaceCheckService(
                                          transactor,
                                          PostgresPlaceCheckRepository(),
                                          PlaceCheckService.Settings(
                                            extant = PlacesConfig.pleiadesExtant,
                                            kinds = pointAreaKinds.toVector
                                              .map(kind => Place.Kind.lift.carried(kind))
                                              .distinct,
                                            batch = PlaceCheckService.Batch.lift
                                              .carried(placesConf.sources.pointAreaFixBatch),
                                            budget = PlaceCheckService.BudgetSeconds.lift.carried(
                                              placesConf.sources.pointAreaFixSeconds
                                            ),
                                            tolerance =
                                              GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
                                          ),
                                          clock
                                        )
                                      ),
                                      clock = clock,
                                      cardPictures = CardService(
                                        opened.transactor,
                                        CardRepo(),
                                        PictureEquivalentsService(opened.transactor, PostgresPictureEquivalents())
                                      ),
                                      cardSettings = cardSettings,
                                      assetLinks = AssetLinkService(
                                        transactor = opened.transactor,
                                        sources = PostgresSourceFacts(PostgresSourceRepository()),
                                        aliases = ResearchLinkAliases(
                                          PostgresArticleRepository(),
                                          LibraryLinkAliases(
                                            PostgresSourceRepository(),
                                            CatalogueLinkAliases(PictureSiteService(transactor, PostgresPictureSites()))
                                          )
                                        ),
                                        site = mediaSite,
                                        repository = AssetLinkRepo()
                                      ),
                                      assets = AssetService(
                                        transactor = opened.transactor,
                                        sources = PostgresSourceFacts(PostgresSourceRepository()),
                                        site = mediaSite,
                                        repository = AssetRepo()
                                      ),
                                      figureMeasure = FigureHeader,
                                      openLibrary = OpenLibraryService(
                                        opened.transactor,
                                        AssetService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          mediaSite
                                        ),
                                        PictureService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        DisplayService(
                                          opened.transactor,
                                          AssetRepo(),
                                          DisplayedRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        ImportStore(opened.transactor, clock)
                                      ),
                                      openLibrarySettings = openLibrarySettings,
                                      coverCandidates = CoverCandidateStore(opened.transactor, PostgresCoverSources()),
                                      sourceDisplays = DisplayService(
                                        opened.transactor,
                                        AssetRepo(),
                                        DisplayedRepo(),
                                        PostgresSourceFacts(PostgresSourceRepository()),
                                        CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                        mediaSite
                                      ),
                                      figureLicences = FigureStore(opened.transactor, PostgresFigureSources(), clock),
                                      illustrations = IllustrationService(
                                        opened.transactor,
                                        AssetService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          mediaSite
                                        ),
                                        PictureService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        DisplayService(
                                          opened.transactor,
                                          AssetRepo(),
                                          DisplayedRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        SourceIllustrations(sources)
                                      ),
                                      illustrationRules = illustrationRules,
                                      illustrationThumbnails = new NewFigure.Thumbnails:
                                        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
                                          val settings = coverSettings.current
                                          converter
                                            .thumbnails(
                                              Conversion.Pixels.lift.rewrapped(settings.thumbPx),
                                              settings.thumbnailTimeoutSeconds
                                            )
                                            .thumbnail(figure)
                                      ,
                                      covers = CoverService(
                                        opened.transactor,
                                        AssetService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          mediaSite
                                        ),
                                        PictureService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        DisplayService(
                                          opened.transactor,
                                          AssetRepo(),
                                          DisplayedRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        )
                                      ),
                                      coverFiles = new CoverService.Files:
                                        def prepare(key: Asset.Key, bytes: Bytes): Either[Problems, ProviderAsset] =
                                          val settings = coverSettings.current
                                          CoverFiles(
                                            settings.maxBytes,
                                            converter.thumbnails(
                                              Conversion.Pixels.lift.rewrapped(settings.thumbPx),
                                              settings.thumbnailTimeoutSeconds
                                            )
                                          ).prepare(key, bytes)
                                        def thumbnail(key: Asset.Key, figure: NewFigure): Option[NewFigure] =
                                          val settings = coverSettings.current
                                          CoverFiles(
                                            settings.maxBytes,
                                            converter.thumbnails(
                                              Conversion.Pixels.lift.rewrapped(settings.thumbPx),
                                              settings.thumbnailTimeoutSeconds
                                            )
                                          ).thumbnail(key, figure)
                                      ,
                                      assetLimit = media.limits.assetBytes,
                                      mediaReads = ReadService(
                                        transactor = opened.transactor,
                                        sources = PostgresSourceFacts(PostgresSourceRepository()),
                                        repository = MediaRepo()
                                      ),
                                      pictures = PictureService(
                                        transactor = opened.transactor,
                                        sources = PostgresSourceFacts(PostgresSourceRepository()),
                                        targets =
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                        site = mediaSite,
                                        assets = AssetRepo()
                                      ),
                                      pictureLimits = PictureControllers.Limits.of(library.maxPage),
                                      imageSettings = imageSettings,
                                      mediaImports = ImportStore(opened.transactor, clock),
                                      mediaStore = MediaStore(
                                        opened.transactor,
                                        PictureService(
                                          opened.transactor,
                                          AssetRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        DisplayService(
                                          opened.transactor,
                                          AssetRepo(),
                                          DisplayedRepo(),
                                          PostgresSourceFacts(PostgresSourceRepository()),
                                          CatalogueTargetFacts(PictureSiteService(transactor, PostgresPictureSites())),
                                          mediaSite
                                        ),
                                        ImportStore(opened.transactor, clock),
                                        PictureCategoryService(opened.transactor, PostgresPictureCategories())
                                      ),
                                      mediaImportSettings = mediaImportSettings,
                                      mediaLicences = mediaLicences,
                                      licences = LicenceCheck(transactor, PostgresLicenceCheck())
                                    ),
                                    clock = clock,
                                    mediaTransactions = opened.transactor,
                                    mediaImportTargets = ImportCatalogue(
                                      opened.transactor,
                                      PictureCatalogueService(opened.transactor, PostgresPictureCatalogue()),
                                      FindingService(opened.transactor, PostgresFindingRepository(), sources)
                                    ),
                                    watchSettings = WatchManagerConfig.settings(layers.resolved).toOption,
                                    backlogSettings = ManagersConfig
                                      .settings(layers.resolved)
                                      .toOption
                                      .flatMap(managers =>
                                        WatchManagerConfig
                                          .backlog(layers.resolved, managers.supervisor.retries)
                                          .toOption
                                      ),
                                    currencySettings = Some(currencySettings),
                                    seedSettings = Some(seedSettings),
                                    goalPlanning = Some(goalPlanning),
                                    autoEnrichSettings = Some(autoEnrichSettings),
                                    acquisitionPlan = Some(acquisitionPlan),
                                    sources = sources,
                                    search = SearchService(
                                      transactor = transactor,
                                      repository = PostgresSearchRepository(),
                                      site = SearchService.Site(
                                        places = PlaceScopeService(transactor, PostgresPlaceScopeRepository()),
                                        snippet = library.searching.snippet.words,
                                        goals = GoalLinks(GoalService(transactor, PostgresGoalRepository()))
                                      )
                                    ),
                                    sourcePlaces = SourcePlacesService(transactor, PostgresSourcePlacesRepository()),
                                    searchLimits = library.searching,
                                    timeline = timeline,
                                    query = QueryService(reader, clock),
                                    originals = originals,
                                    ingestQueue = worker,
                                    uploadLimit = ingest.limits.uploadBytes,
                                    findings = FindingService(
                                      transactor = transactor,
                                      repository = PostgresFindingRepository(),
                                      sources = sources
                                    ),
                                    citations = CitationService(
                                      transactor = transactor,
                                      repository = PostgresEdgeRepository(),
                                      site = CitationService.Site(
                                        sources = sources,
                                        articles = ArticleTitles(articles),
                                        depth = library.graph.depth,
                                        deepest = library.graph.maxDepth
                                      )
                                    ),
                                    sourceArticles = ArticleTitles(articles),
                                    sourceNotes = NoteYaml(),
                                    doiResolver = shown.doiResolver,
                                    upstreamQuotas = quotas,
                                    coreLimits = coreLimits,
                                    worklist = worklist,
                                    candidates = CandidateService(transactor, PostgresCandidateRepository(), clock),
                                    attempts = AttemptService(transactor, PostgresAttemptRepository(), worklist),
                                    acquisitionClock = clock,
                                    verdictSettings = verdicts,
                                    acquisitionGeneration = new Live[Option[Attempt.Generation]]:
                                      def current: Option[Attempt.Generation] = Some(fetching.generation)
                                    ,
                                    recheckSettings = recheckSettings,
                                    recheckSchedule = recheckSchedule,
                                    sweepSettings = sweepSettings,
                                    searching = HttpCandidates(
                                      summon[Http],
                                      scholarlySettings,
                                      candidateAddresses,
                                      new Live[Option[Secret[Header.Value]]]:
                                        def current: Option[Secret[Header.Value]] = plugins.current
                                          .credential(Plugin.Info.Id("oa-core"), Credential.Setting("api-key"))
                                          .map(_.map(Header.Value.lift.rewrapped(_)))
                                      ,
                                      budgets.searching,
                                      clock
                                    ),
                                    candidateLimits = candidateLimits,
                                    discovery = Discovery(sources, scholarly, assessments, discoverySettings),
                                    retractions =
                                      Retraction.Mirror(scholarly, assessments, scholarlySettings.retractions),
                                    fetching = fetching,
                                    acquirePolicy = acquirePolicy,
                                    sourceChecks = SourceChecks(
                                      transactor,
                                      PostgresCheckRepository(),
                                      SourceChecks.Site(
                                        sources = sources,
                                        suggestions = sourceLint.suggestions,
                                        budget = library.reindexChars,
                                        parser = MarkdownParser.tables
                                      )
                                    ),
                                    ocrParallelism = ocr.converter.parallelism,
                                    collectionCallBudget = pluginHost.callSeconds.period
                                  ),
                                  clock = clock,
                                  mediaTransactions = opened.transactor,
                                  articles = articles,
                                  ledgers = LedgerService(opened.transactor, PostgresLedgerRepository()),
                                  researchManagers = ResearchManagersConfig.read(layers.resolved).toOption,
                                  enrichment = Some(enrichment),
                                  researchWorkflows = Some(researchWorkflows),
                                  articleFollower = GoalLinkFollower(GoalService.References(PostgresGoalRepository())),
                                  acquisitionClock = clock,
                                  research = research
                                ),
                                clock = clock,
                                mediaTransactions = opened.transactor,
                                backups = backups,
                                bundles = BundleWiring.live(
                                  bundleSettings,
                                  mergeSettings,
                                  DataComposition.dataRegistry,
                                  Vector(
                                    BundleWiring.automation(
                                      transactor,
                                      opened.transactor,
                                      sources,
                                      articles,
                                      Carried.Site(clock, Ids(clock, SecureRandom()), origin.id)
                                    ),
                                    BundleWiring
                                      .catalogue(
                                        transactor,
                                        opened.transactor,
                                        sources,
                                        bundleSettings.current.page,
                                        GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
                                      ),
                                    BundleWiring
                                      .library(
                                        transactor,
                                        assessments,
                                        originalFiles,
                                        bundleSettings.current,
                                        library.chunkChars
                                      ),
                                    BundleWiring.research(transactor, opened.transactor, bundleSettings.current.chunk),
                                    BundleWiring
                                      .media(transactor, opened.transactor, sources, articles, bundleSettings.current),
                                    BundleWiring.personal(transactor, opened.transactor),
                                    BundleWiring.identity(transactor)
                                  ),
                                  OriginService(opened.transactor, PostgresOriginRepository()),
                                  transactor,
                                  opened.transactor,
                                  Migrator.lastDataChange(schema),
                                  backups.permit,
                                  clock,
                                  sources,
                                  assessments,
                                  originalFiles,
                                  library.chunkChars,
                                  media.limits.assetBytes,
                                  GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm),
                                  Carried.Site(clock, Ids(clock, SecureRandom()), origin.id)
                                ),
                                merges = MergeWiring.live(
                                  transactor,
                                  opened.transactor,
                                  sources,
                                  articles,
                                  Carried.Site(clock, Ids(clock, SecureRandom()), origin.id),
                                  backups.permit,
                                  historySettings,
                                  mergeWait,
                                  clock
                                ),
                                maintenance = MaintenanceWiring.live(
                                  maintenanceSettings,
                                  backups,
                                  opened,
                                  database,
                                  reader,
                                  held,
                                  environment.get("PATH"),
                                  clock
                                ),
                                lintLimit = Live.fixed(lintLimit)
                              ),
                              clock = clock,
                              mediaTransactions = opened.transactor,
                              bookmarks = BookmarkService(
                                transactor = transactor,
                                repository = PostgresBookmarkRepository(),
                                site = BookmarkService.Site(
                                  clock = clock,
                                  ids = Ids(clock, SecureRandom()),
                                  origin = origin.id,
                                  referables = owners.referables
                                )
                              ),
                              notes = NoteService(
                                transactor = transactor,
                                repository = PostgresNoteRepository(),
                                site = NoteService.Site(
                                  clock = clock,
                                  ids = Ids(clock, SecureRandom()),
                                  origin = origin.id,
                                  referables = owners.referables
                                )
                              ),
                              reading = ReadingService(
                                transactor = transactor,
                                repository = PostgresReadMarkRepository(),
                                site = ReadingService.Site(
                                  clock = clock,
                                  ids = Ids(clock, SecureRandom()),
                                  origin = origin.id,
                                  referables = owners.referables,
                                  readables = owners.readables
                                )
                              ),
                              seen = SeenService(
                                transactor = opened.transactor,
                                repository = PostgresSeenRepository(),
                                clock = clock
                              ),
                              noteLength = noteLength
                            )
                            val composition: Composition = composed
                            Scope.supervisedWith(composition, log.periodic) {
                              if pluginHost.runtimes.isDefined then retainedHome.start()
                              try {
                                composition
                                  .startWorkers()
                                  .fold(
                                    problems => {
                                      Logger.root
                                        .error(s"the background jobs could not be recovered: ${problems.toString}")
                                      ServerExit.Failed
                                    },
                                    _ => {
                                      val hosts =
                                        layers.resolved.getStringList("histmersion.server.host").asScala.toList
                                      val port = layers.resolved.getInt("histmersion.server.port")
                                      val requestTimeout = ScalaDuration(
                                        layers.resolved.getLong("histmersion.server.request-timeout-seconds"),
                                        TimeUnit.SECONDS
                                      )
                                      Scope.retrying(Duration.ofSeconds(1), Periodic.Name("storage"))(
                                        composition.authorizer
                                          .lend(Grant.SettingsRead, Principal.Local)(
                                            composition.storageControllers.refresh()
                                          )
                                      )
                                      Scope
                                        .retrying(database.lockCheck.every, Periodic.Name("database-lock"))(
                                          held.check()
                                        )
                                      Scope.retrying(Duration.ofSeconds(1), opened.workers, Periodic.Name("map-tiles"))(
                                        composition.authorizer
                                          .lend(Grant.CatalogueWrite, Principal.Local)(
                                            composition.mapTiles.current.rebuild
                                          )
                                          .flatMap(identity)
                                      )
                                      Scope
                                        .retrying(
                                          Duration.ofSeconds(1),
                                          opened.workers,
                                          Periodic.Name("catalogue-jobs")
                                        )(
                                          composition.authorizer
                                            .lend(Grant.CatalogueWrite, Principal.Local) {
                                              composition.runner.drain()
                                              composition.refinement.drain()
                                            }
                                        )
                                      Scope
                                        .retrying(Duration.ofSeconds(1), opened.workers, Periodic.Name("retractions"))(
                                          composition.authorizer
                                            .lend(Grant.LibraryWrite, Principal.Local)(composition.retractions.drain())
                                            .flatMap(identity)
                                        )
                                      Scope.retrying(
                                        Duration.ofSeconds(1),
                                        opened.workers,
                                        Periodic.Name("acquisition-recheck")
                                      )(
                                        composition.authorizer
                                          .lend(Grant.LibraryWrite, Principal.System(SystemRole.LibraryHousework))(
                                            composition.rechecking.tick()
                                          )
                                          .flatMap(identity)
                                      )
                                      ManagersConfig.settings(layers.resolved) match
                                        case Right(managing) =>
                                          Scope.retrying(managing.tick, opened.workers, Periodic.Name("managers"))(
                                            composition.managerTick(managing)
                                          )
                                        case Left(error) =>
                                          Logger.root.warn(s"managers not started: ${error.toString}")
                                      Scope
                                        .retrying(Duration.ofSeconds(1), opened.workers, Periodic.Name("event-jobs"))(
                                          composition.authorizer
                                            .lend(Grant.CatalogueRead, Principal.Local)(
                                              composition.authorizer
                                                .lend(Grant.CatalogueWrite, Principal.Local)(
                                                  composition.eventsRunner.drain()
                                                )
                                                .flatMap(identity)
                                            )
                                            .flatMap(identity)
                                        )
                                      Scope
                                        .retrying(Duration.ofSeconds(1), opened.workers, Periodic.Name("basemap-jobs"))(
                                          composition.authorizer
                                            .lend(Grant.SettingsWrite, Principal.Local)(
                                              composition.basemapRunner.drain()
                                            )
                                            .flatMap(identity)
                                        )
                                      reload.watching match
                                        case Reload.Watching.Off          => ()
                                        case Reload.Watching.On(debounce) =>
                                          Files.mount(Location.UserConfig, root) match
                                            case Left(problems) =>
                                              Logger.root
                                                .error(s"the settings file cannot be watched: ${problems.toString}")
                                            case Right(watched) =>
                                              Watcher(watched, settingsKey).watch(debounce.period) { () =>
                                                val reloaded = composition.reloading.reload()
                                                reloaded.result match
                                                  case Reload.Result.Refused(problems) =>
                                                    Logger.root.error(
                                                      s"the changed settings were not applied: ${problems.toString}"
                                                    )
                                                  case Reload.Result.Unchanged =>
                                                    Logger.root.info(
                                                      s"the settings file changed; nothing applies in place, " +
                                                        s"restart for ${reloaded.changes.restartOnly.mkString(", ")}"
                                                    )
                                                  case Reload.Result.Published(rebuilt, _, _) =>
                                                    Logger.root.info(
                                                      s"the settings were reloaded: generation ${reloaded.generation.toString}, " +
                                                        s"rebuilt ${rebuilt.mkString(", ")}"
                                                    )
                                              }
                                      val options = composition.options
                                      val endpoints =
                                        composition
                                          .served(using StreamResponse.Transport.within(summon[Scope]))
                                          .toList ++ composition.pages.endpoints ++
                                          WebPage(
                                            index,
                                            loader,
                                            build,
                                            composition.authentication,
                                            WebPage.TileOrigins.of(
                                              composition.page.tiles.shown,
                                              composition.page.tilesMuted.shown
                                            ),
                                            composition.pageTheme
                                          ).endpoints
                                      val listeners = Serving.listened(hosts, port)((host, chosen) =>
                                        summon[Scope].lendingWith(composition)(
                                          NettySyncServer(
                                            options,
                                            composition.transport(
                                              netty
                                                .requestTimeout(requestTimeout)
                                                .idleTimeout(requestTimeout)
                                            )
                                          )
                                            .host(host)
                                            .port(chosen)
                                            .addEndpoints(endpoints)
                                            .start()
                                        )
                                      )(_.port)
                                      HttpReadiness
                                        .checked(hosts.headOption.getOrElse("127.0.0.1"), listeners.port)(using
                                          composition.pluginHttp
                                        )
                                        .fold(
                                          problems =>
                                            Logger.root.error(s"the HTTP listener is not ready: ${problems.toString}")
                                            listeners.bindings.foreach(_.stop())
                                            composition.log.writer.round()
                                            ServerExit.Failed
                                          ,
                                          _ =>
                                            Logger.root.info(
                                              s"Histmersion listening on ${hosts.mkString(", ")}, port ${listeners.port.toString}"
                                            )
                                            val asked =
                                              try listening.listening(composition, listeners.port, stop)
                                              finally listeners.bindings.foreach(_.stop())
                                            composition.log.writer.round()
                                            asked
                                        )
                                    }
                                  )
                              } finally composition.stopRuns()
                            }
                          }
                      }
              }
            }
      }
    }) match
      case Left(problems) =>
        Logger.root.error(s"the bundled PostgreSQL could not be supervised: ${problems.toString}")
        ServerExit.Failed
      case Right(Left(problems)) =>
        Logger.root.error(s"the database could not be opened: ${problems.toString}")
        ServerExit.Failed
      case Right(Right(Left(problems))) =>
        Logger.root.error(s"another server holds the database: ${problems.toString}")
        ServerExit.Failed
      case Right(Right(Right(exit))) => exit
    started.left.map { problem =>
      Logger.root.error(s"the settings could not be read: $problem")
      ServerExit.Failed
    }.merge
