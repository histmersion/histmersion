package com.histmersion
package server

import api.automation.agents.RunOperations
import api.automation.managers.ManagerOperations
import api.automation.models.{ModelOperations, ProbeInfo}
import api.data.diagnostics.AboutOperations
import api.data.exchange.BundleOperations
import api.data.maintenance.MaintenanceOperations
import api.jobs.JobsOperations
import api.kernel.operation.{Catalogue, Command, Operation}
import api.library.ingest.IngestOperations
import api.personal.PersonalOperations
import api.plugins.PluginsOperations
import api.settings.instance.{About, InstanceOperations}
import config.automation.{
  GoalPlanningConfig,
  ManagersConfig,
  ModelSettingsConfig,
  PlanConfig,
  RunWatchdogConfig,
  SpendingConfig,
  StepConfig
}
import config.library.OcrConfig
import config.library.{AcquisitionWorkflowConfig, EnrichmentConfig}
import config.research.{CompileArticleConfig, InferFilterConfig, ProposeArticlesConfig, ReviewArticleConfig}
import config.settings.Layers
import domain.automation.agents.{
  AgentGateway,
  AgentRole,
  DurableSupervisor,
  DurableWorker,
  Engine,
  Lease,
  LentTools,
  ProbeTools,
  RunControllers,
  RunHandlers,
  RunOptionsParser,
  RunPrograms,
  RunRetention,
  RunSelection,
  RunService,
  RunStarters,
  RunSteps,
  RunSupervisor,
  RunToken,
  StepJournal,
  StepTokens,
  ToolName
}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.approvals.ApprovalSettlement
import domain.automation.autopilot.Housekeeper
import domain.automation.goals.GoalPlanning
import domain.automation.managers.{
  ManagerControllers,
  ManagerService,
  ManagersHandlers,
  RaisedTasks,
  ScheduleService,
  Steering,
  Supervisor
}
import domain.automation.models.{
  Budgets,
  JsonAnswer,
  ModelClients,
  ModelControllers,
  ModelHandlers,
  ModelSettings,
  ModelStep,
  PlanRefresh,
  PluginModelClients,
  ProviderControllers,
  ReservingClients,
  Spending
}
import domain.automation.workflows.ObjectiveProgress
import domain.catalogue.gazetteer.{GazetteerJobKinds, Geocode}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.ingest.Ingest
import domain.library.ingest.IngestJobKinds
import domain.library.search.{PostgresSourcePlacesRepository, SourcePlacesService}
import domain.library.workflows.{AcquisitionSweep, AutoEnrichment, EnrichSource}
import domain.personal.{BookmarkService, Note, NoteService, ReadingService, Seen, SeenService}
import domain.research.workflows.{CompileArticle, InferFilter, ProposeArticles, ReviewArticle}
import kernel.boundary.text.Show.shown
import operations.registry.{Handlers, Mcp, OperationReference, Tool}
import plugin.api.Registry as PluginRegistry
import server.views.{AboutControllers, AboutHandlers}
import util.data.maintenance.{Maintenance, MaintenanceControllers, MaintenanceService, VacuumJobs}
import util.data.maintenance.handlers.MaintenanceHandlers
import util.database.{Savepoints, SharedMemory, SharedTransactor, Writes}
import util.http.Http
import util.identity.{OriginService, PostgresOriginRepository}
import util.jobs.{Job, JobsControllers, JobService, JobsHandlers, PostgresJobRepository, RunJobs}
import util.jobs.stored.JobTable
import util.nonempty.NonEmptyVector
import util.plugins.{PluginsControllers, PluginsHandlers}
import util.runtime.Response as StreamResponse
import util.runtime.{Graph, Hot, Live, Plan, Scope, Serial}
import util.settings.Setting
import util.settings.instance.{InstanceControllers, InstanceHandlers, InstanceInspections, PageReadings}

import hearth.kindlings.di.DI
import hearth.kindlings.optics.syntax.*
import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.Clock

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class Composition(
    val dataPart: DataComposition,
    private val clock: Clock,
    val bookmarks: BookmarkService,
    val notes: NoteService,
    val reading: ReadingService,
    val seen: SeenService,
    val noteLength: Live[Note.Length],
    private val mediaTransactions: SharedTransactor & Savepoints
) extends SharedCapability:
  export dataPart.{
    admitted as _,
    endpoints as _,
    listing as _,
    options as _,
    references as _,
    requirements as _,
    served as _,
    servedWith as _,
    tools as _,
    *
  }
  private[server] def options: NettySyncServerOptions = dataPart.options
  private def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    dataPart.admitted(catalogue, handlers)

  def startWorkers()(using Scope): Either[Problems, Unit] =
    for
      _ <- recoverKinds(recoveredKinds.toList)
      count <- ingestQueue.recover(IngestAuthority(authorizer))
      _ <- recheckControllers.recover()
      _ <- startRuns()
    yield
      Logger.root.info(s"OCR recovery: $count unfinished job(s) marked failed")
      generateAgentTrees()
      log.writer.run()
      converterSupervisor.start()
      val _ = Scope.fork(backups.jobs.run())
      val _ = Scope.fork(housekeeping.run(housekeepingJobs))
      watchBacklog.foreach { backlog =>
        val _ = Scope.fork(backlogDrains.serve(backlogWork(backlog)))
      }
      seedingParts.foreach { (backlog, store, focus, settings) =>
        val _ = Scope.fork(seedingPasses.serve(seedingWork(backlog, store, focus, settings)))
      }
      val _ = Scope.fork(vacuumJobs.run())
      val _ = Scope.fork(mergeApplyJobs.run())
      val _ = Scope.fork(mediaRunner.run(problems => Logger.root.error(s"a media job failed: ${problems.toString}")))
      val pictures = ingestPictures()
      val enrichment = ingestEnrichment
      OcrConfig.Parallelism.workers(ocrParallelism).foreach { _ =>
        val _ = Scope.fork(ingestQueue.run(pictures, enrichment, IngestAuthority(authorizer)))
      }

  private def startRuns()(using Scope): Either[Problems, Unit] = runSupervisor match
    case Some(supervisor) => supervisor.start()
    case None             => Right(())

  private lazy val ingestEnrichment: Ingest.Enrichment =
    (autoEnrichSettings, runStorage, runEngine, runSupervisor, modelChoice, modelSpending) match
      case (Some(settings), Some(storage), Some(engine), Some(supervisor), Some(choice), Some(spending)) =>
        AutoEnrichment(
          sources,
          storage.runs,
          (managerStore, managersSettings.map(_.running)) match
            case (Some(store), Some(ManagersConfig.Running.On)) => ManagedEnrichment(store, managerKinds)
            case _ => RunEnrichmentDispatch(engine, supervisor, choice.selection, spending.settings),
          settings,
          answers,
          Serial()
        )
      case _ => Ingest.Enrichment.none

  def stopRuns(): Unit = runSupervisor.foreach(
    _.close().left.foreach(problems => Logger.root.error(s"run supervision could not stop: ${problems.toString}"))
  )

  @tailrec private def recoverKinds(entries: List[Job.Kinds.Entry]): Either[Problems, Unit] = entries match
    case Nil           => Right(())
    case entry :: rest =>
      jobs.interrupted(entry.kind) match
        case Left(problems) => Left(problems)
        case Right(count)   =>
          Logger.root.info(s"${entry.kind} recovery: $count unfinished job(s) marked failed")
          recoverKinds(rest)

  lazy val pageReadings: PageReadings = ServerPageReadings(basemap, runSupervision)

  lazy val listing: Command.Listing = Command.Listing(
    registry.commands[InstanceOperations](InstanceOperations) ++
      registry.commands[AboutOperations](AboutOperations) ++
      registry.commands[PluginsOperations](PluginsOperations) ++
      dataPart.listing.commands ++
      registry.commands[PersonalOperations](PersonalOperations) ++
      registry.commands[JobsOperations](JobsOperations) ++
      registry.commands[MaintenanceOperations](MaintenanceOperations) ++
      registry.commands[RunOperations](RunOperations) ++
      registry.commands[ManagerOperations](ManagerOperations) ++
      registry.commands[ModelOperations](ModelOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    InstanceOperations.requirements ++ AboutOperations.requirements ++ PluginsOperations.requirements ++
      dataPart.requirements.all ++ PersonalOperations.requirements ++ JobsOperations.requirements ++
      MaintenanceOperations.requirements ++ RunOperations.requirements ++ ManagerOperations.requirements ++
      ModelOperations.requirements
  )
  lazy val pluginsControllers: PluginsControllers =
    val order: Live[Vector[PluginRegistry.Id]] = fetchOrder
    val spent: Option[ModelSpending] = modelSpending
    PluginsControllers(
      plugins,
      answers,
      new PluginsControllers.Named:
        def fetchChain: Vector[PluginRegistry.Id] = order.current
        def modelProviders: Either[Problems, Vector[PluginRegistry.Id]] = spent match
          case None           => Right(Vector.empty)
          case Some(spending) =>
            spending.saved.saved.map { saved =>
              AgentRole.values.toVector
                .flatMap(role => saved.chain(role, spending.defaults.current).value.toOption.toVector)
                .flatMap(_.models)
                .map(_.provider)
                .distinct
                .map(provider => PluginRegistry.Id.lift.carried(provider))
            },
      relinkRecord
    )
  lazy val pluginsHandlers: PluginsHandlers = PluginsHandlers(pluginsControllers, authorizer)
  lazy val inspections: InstanceInspections = new InstanceInspections:
    def read: Either[Problems, About.Inspections] = authorizer
      .lend(operations.grant.Grant.LibraryRead, domain.kernel.principal.Principal.Local)(acquisitionAbout.inspect())
      .flatten
    def converter: Option[InstanceInspections.Converter] =
      converterHealth.health.map(
        _.fold(_ => InstanceInspections.Converter.Unreachable, _ => InstanceInspections.Converter.Reachable)
      )
  lazy val instanceControllers: InstanceControllers = InstanceControllers(
    info,
    build,
    schema,
    authorizer,
    jobs,
    settings,
    page,
    listing,
    requirements,
    inspections,
    log.periodic,
    pageReadings
  )
  lazy val instanceHandlers: InstanceHandlers = DI.wire[InstanceHandlers]
  lazy val aboutControllers: AboutControllers^ = AboutControllers(
    instanceControllers,
    diagnostics,
    storageControllers,
    AgentLeaseReading(runStorage.map(_.leases), runOwners, clock)
  )
  lazy val aboutHandlers: AboutHandlers^ = AboutHandlers(aboutControllers, authorizer)
  lazy val boardTallies: Seen.Tallies = BoardTallies(queues, approvals, goals)
  lazy val personal: PersonalComposition =
    PersonalComposition(bookmarks, notes, reading, seen, noteLength, boardTallies, listLimit, authorizer)
  export personal.{marksControllers, marksHandlers}

  lazy val jobKinds: Job.Kinds[?]^ =
    new Job.Kinds(
      Vector(
        dataPart.researching.library.media.catalogue.agents.runs.util.basemapRunner,
        vacuumJobs,
        dataPart.mergeApplyJobs,
        dataPart.mediaRunner.control,
        dataPart.mediaRunner.coverControl,
        dataPart.researching.library.media.catalogue.runner.control,
        dataPart.researching.library.rechecking.control
      ) ++ dataPart.researching.library.media.catalogue.eventsRunner.controls,
      Vector(
        IngestJobKinds.Ingest,
        IngestJobKinds.Reocr,
        JobTable.registeredRuns,
        GazetteerJobKinds.PlacesFetch,
        GazetteerJobKinds.PlacesHierarchy,
        GazetteerJobKinds.SiteTypes
      )
    )
  private def recoveredKinds: Vector[Job.Kinds.Entry] = jobKinds.controlled
  lazy val jobsControllers: JobsControllers^ = new JobsControllers(jobs, jobKinds, jobLimits, clock)
  lazy val jobsHandlers: JobsHandlers^ = new JobsHandlers(jobsControllers, authorizer)
  lazy val maintenanceService: MaintenanceService = maintenance.service(
    new Maintenance.Owners:
      def guarded(using ReadTx): Either[Problems, Maintenance.Rows] = sources.guarded
      def reindex(slice: Maintenance.Slice, creator: Creator)(using
          Granted.SettingsWrite
      ): Either[Problems, Maintenance.Reindexed] =
        sources.reindexed(slice, maintenance.budget.current, creator)
    ,
    maintenanceRecovery,
    runSupervisor
  )
  lazy val maintenanceRecovery: Maintenance.Recovery =
    new Maintenance.Recovery:
      def invalidate()(using quiet: Writes.Quiet): Vector[Problems] =
        modelSpending.foreach(_ => admissions.invalidate())
        storageCache.invalidate()
        Vector(runner.restored(), refinement.restored(), basemapRunner.restored(), rechecking.restored())
          .flatMap(_.left.toOption)
      def reconcile(transactor: Transactor, creator: Creator)(using
          granted: Granted.SettingsWrite,
          quiet: Writes.Quiet
      ): Vector[Problems] =
        val _ = creator
        val restored = JobService(transactor, PostgresJobRepository(), clock, ids)
        val placed = SourcePlacesService(transactor, PostgresSourcePlacesRepository()).restored.left.toOption.toVector
        val origins = OriginService(transactor, PostgresOriginRepository()).here() match
          case Left(problems) => Vector(problems)
          case Right(here)    =>
            Vector(
              sources.restored(here.id),
              bookmarks.restored(here.id),
              notes.restored(here.id),
              reading.restored(here.id),
              articleWriting.restored(here.id)
            ).flatMap(_.left.toOption)
        val kinds = Vector(
          Job.Kind("ingest"),
          Job.Kind("reocr"),
          Job.Kind("init"),
          Job.Kind("places-hierarchy"),
          Job.Kind("site-types"),
          Job.Kind("acquire_recheck"),
          Job.Kind("places-fetch"),
          Job.Kind("events-import"),
          Job.Kind("events-candidates"),
          Job.Kind("events-rederive"),
          Job.Kind("media-import"),
          Job.Kind("media-covers"),
          Job.Kind("merge-apply")
        ) ++ recoveredKinds.map(_.kind)
        val spending = modelSpending.toVector.flatMap(_.restored(admissions, transactor).left.toOption)
        placed ++ origins ++ spending ++ kinds.distinct.flatMap(kind => restored.interrupted(kind).left.toOption)
  lazy val vacuumJobs: VacuumJobs = VacuumJobs(maintenanceService, jobs, maintenance.admission, answers)
  lazy val maintenanceControllers: MaintenanceControllers =
    MaintenanceControllers(
      maintenanceService,
      vacuumJobs,
      backups.settings,
      maintenance.settings,
      answers,
      JobsControllers.info
    )
  lazy val maintenanceHandlers: MaintenanceHandlers = MaintenanceHandlers(maintenanceControllers, authorizer)
  lazy val runControllers: Option[RunControllers] =
    (runStorage, runEngine, runSupervisor, modelSpending, runReading) match
      case (Some(storage), Some(engine), Some(supervisor), Some(spending), Some(reading)) =>
        Some(
          RunControllers(
            storage.runs,
            storage.journal,
            engine,
            supervisor,
            new RunControllers.Defaults:
              def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun] =
                spending.spending.map(_.budgets.run)
            ,
            agentStateLimits,
            reading,
            clock,
            ResearchWorkflowsWiring.comparisons
          )
        )
      case _ => None
  lazy val runHandlers: Handlers[RunOperations] = RunHandlers(runControllers, authorizer)
  lazy val managerControllers: Option[ManagerControllers] =
    (managerStore, scheduleStore, hintBook, managersSettings) match
      case (Some(store), Some(schedules), Some(book), Some(settings)) =>
        Some(
          ManagerControllers(
            store,
            Steering(
              store,
              managerKinds,
              runControllers.fold(Steering.Runs.none)(ManagerControllers.EngineRuns(_)),
              managerDecisions,
              mediaTransactions,
              clock
            ),
            book,
            schedules,
            goalControllers,
            runControllers,
            mediaTransactions,
            ManagerControllers.Limits(
              page = Steering.Count.lift.carried(searchLimits.page),
              most = Steering.Count.lift.carried(searchLimits.most),
              least = settings.minInterval
            ),
            ManagerReadouts(runStorage.map(_.journal), watchBacklog, clock)
          )
        )
      case _ => None
  lazy val managerHandlers: ManagersHandlers = ManagersHandlers(managerControllers, authorizer)

  def managerTick(settings: ManagersConfig.Settings): Either[Problems, Unit] =
    given Creator = Creator.Automated(
      Creator.Part.Known(Creator.Plugin("engine")),
      Creator.Part.Known(Creator.Workflow("managers")),
      Creator.Part.Known(Creator.Agent.Code),
      Creator.Part.Known(Creator.Surface.Internal)
    )
    (managerStore, scheduleStore, runStorage, modelSpending, runSupervisor.flatMap(_.lease), settings.running) match
      case (Some(store), Some(schedules), Some(storage), Some(spending), Some(lease), ManagersConfig.Running.On) =>
        managerRound(store, schedules, storage, spending, lease, settings)
      case (_, _, _, _, _, ManagersConfig.Running.On | ManagersConfig.Running.Off) => Right(())

  private def managerRound(
      store: ManagerService,
      schedules: ScheduleService,
      storage: RunStorage,
      spending: ModelSpending,
      lease: Lease,
      settings: ManagersConfig.Settings
  )(using Creator): Either[Problems, Unit] =
    runEngine match
      case None         => Right(())
      case Some(engine) =>
        val kinds = agentRegistry.kinds
        val busy = Housekeeping.Maintenance(backups.permit, housekeeping)
        val chores = autopilotStore match
          case Some(autopilot) =>
            Housekeeper(
              autopilot,
              agentRegistry.contributions.housework ++ housekeeping.entries ++ autopilotWork ++
                seedingParts.map(_ => seedingPasses).toVector ++ watchBacklog.map(_ => backlogDrains).toVector,
              busy,
              clock
            )
          case None => Supervisor.Chores.none
        for
          passes <- scheduler.flatMap(_.toRight(NonEmptyVector.one(AgentsComposition.Unconfigured.Scheduler)))
          _ <- storage.leases.fenced(lease)(Supervisor.ensured(store, kinds))
          listed <- store.listed
          _ = modelStandingRefresh.refreshed(listed, kinds)
          report <- Supervisor(
            store,
            storage.runs,
            engine,
            storage.leases,
            schedules,
            kinds,
            managerDecisions,
            RaisedTasks(queues, summon[Creator]),
            passes,
            settings.supervisor,
            new Supervisor.Caps:
              def run: Either[Problems, Budgets.PerRun] = spending.spending.map(_.budgets.run)
            ,
            clock,
            HeldSources(sources)
          ).tick(lease, chores)
        yield report.failures.foreach(failure =>
          Logger.root.warn(s"manager tick: ${failure.manager.toString}: ${failure.problems.toString}")
        )

  val runSupervisor: Option[RunSupervisor] =
    (runEngine, runStorage, modelSpending, runSupervision) match
      case (Some(engine), Some(storage), Some(spending), Some(policy)) =>
        given Creator = Creator.unrecorded
        val supervisor: RunSupervisor = DurableSupervisor(
          engine,
          storage.leases,
          runOwners,
          policy,
          StepTokens(runTokens, authorizer, spending.tokenGrace),
          new DurableWorker.Reporter:
            def report(problems: Problems): Unit =
              Logger.root.error(s"run supervision failed: ${problems.toString}")
        )
        Some(supervisor)
      case _ => None

  lazy val runEngine: Option[Engine] =
    (runStorage, modelSpending, runWatchdog, runSupervision) match
      case (Some(storage), Some(spending), Some(watchdog), Some(policy)) =>
        val retention = new Live[Option[RunRetention]]:
          def current: Option[RunRetention] = policy.current.retention
        val programs: Engine.Workflows = runGraph match
          case Some(graph) =>
            val versions: Vector[(RunJobs.Pipeline, RunJobs.Version)] =
              agentRegistry.programs.map(program => program.pipeline -> program.version)
            RunGenerations(
              graph,
              new RunGenerations.Programs:
                def pipelines: Set[RunJobs.Pipeline] = versions.map((pipeline, _) => pipeline).toSet
                override def validate(request: RunService.Request): Either[Problems, RunService.Request] =
                  RunOptionsParser.read(request.params) match
                    case Left(problems) => Left(problems)
                    case Right(_)       =>
                      runAdmission
                        .admitted(request, agentRegistry.contributions.workflows)
                        .flatMap(targeted =>
                          agentRegistry.programs.find(_.pipeline == targeted.pipeline) match
                            case Some(program) => program.admitted(targeted)
                            case None          => Right(targeted)
                        )
                override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] =
                  versions.collectFirst { case (registered, version) if registered == pipeline => version }
                def run(record: RunService.Record, steps: RunSteps)(using Hot.Pinned): Either[RunSteps.Halt, Unit] =
                  spending.retained match
                    case Left(problems) => Left(RunSteps.Halt.Pause(problems))
                    case Right(priced)  =>
                      val fixed = new ReservingClients.Settings:
                        def spending: Either[Problems, Spending] = Right(priced)
                      val clients: PluginModelClients = pinnedModels(plugins.retained)
                      assembledPrograms(
                        clients,
                        fixed,
                        Live.fixed(agentGeneration.retained),
                        Live.fixed(spending.steps.retained),
                        spending.tokenGrace,
                        storage.journal
                      )
                        .run(record, steps)
            )
          case None =>
            assembledPrograms(
              pluginModels,
              spending.settings,
              agentGeneration,
              spending.steps,
              spending.tokenGrace,
              storage.journal
            )
        val engine: Engine = Engine(
          storage.runs,
          storage.journal,
          storage.leases,
          programs,
          clock,
          SharedMemory(),
          RunErrors(answers, ids, EnrichmentWording()),
          watchdog,
          retention,
          Some(runApprovals),
          runDrain
        )
        Some(engine)
      case _ => None

  private def assembledPrograms(
      clients: ModelClients,
      spending: ReservingClients.Settings,
      generation: Live[AgentGeneration],
      limits: Live[ModelStep.Limits],
      grace: Live[RunToken.Grace],
      journal: StepJournal
  ): Engine.Workflows = RunPrograms(
    agentRegistry.programs,
    RunStarters(managerKinds),
    agentRegistry.contributions,
    authorizer,
    StepTokens(runTokens, authorizer, grace),
    RunBudgetClients(clients, admissions, spending, clock, journal),
    spending,
    RunWhole(generation),
    limits,
    selection = modelChoice match
      case Some(choice) => choice.selection
      case None         => RunSelection.unconfigured
    ,
    options = Some(RunOptionsParser),
    admission = runAdmission
  )

  lazy val modelHandlers: Handlers[ModelOperations] = (modelSpending, modelChoice) match
    case (Some(spending), Some(choice)) =>
      ModelHandlers(
        ModelControllers(
          spending.saved,
          spending.defaults,
          choice.picker,
          spending.pools,
          choice.plans,
          spending.plans,
          clock,
          contributions,
          ModelControllers.Engine(
            agentRegistry.contributions.workflows.map(_.id),
            schedulerSettings.map(_.maxRuns)
          )
        ),
        ProviderControllers(
          spending.saved,
          spending.defaults,
          choice.picker,
          models,
          spending.settings,
          ProbeSubjects(sources, promptSource),
          ProbeTools(agentRegistry.contributions),
          JsonAnswer.of[ProbeInfo.Answer](ProviderControllers.shape),
          spending.steps,
          clock
        ),
        authorizer
      )
    case _ =>
      new Handlers[ModelOperations]:
        def answer[I, O](operation: ModelOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
          Left(NonEmptyVector.one(Spending.Problem.Unconfigured))

  private lazy val runChildren: CompileArticle.Children = new CompileArticle.Children:
    def started(parent: RunService.Record, child: RunService.Request)(using
        Creator
    ): Either[Problems, RunService.Record] =
      (runEngine, runStorage, modelSpending) match
        case (Some(engine), Some(storage), Some(spending)) =>
          for
            held <- storage.leases.holder(Lease.Name.agents)
            lease <- held.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
            caps <- spending.spending.map(_.budgets.run)
            record <- engine.start(
              lease,
              child
                .modify(_.specification.budgetUsd)
                .setTo(Some(RunJobs.BudgetUsd.lift.carried(caps.usd)))
                .modify(_.specification.budgetTokens)
                .setTo(Some(RunJobs.BudgetTokens.lift.carried(caps.tokens)))
            )
          yield record
        case _ => Left(NonEmptyVector.one(RunControllers.Refused.Unavailable))

  lazy val compileArticleWorkflow: Option[CompileArticle] = (researchWorkflows, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        ResearchWorkflowsWiring(
          articles,
          sources,
          search,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalPolicy,
          queues,
          authorizer,
          inputs,
          choice.selection,
          promptSource,
          clock
        ).compileArticle(
          ResearchWorkflowsWiring.Compiling(articleWriting, drafts, citations, goalRecords, runChildren)
        )
      )
    case _ => None

  def objectives: Vector[ObjectiveProgress] = agentRegistry.contributions.objectives
  def offered: Vector[ToolName] = agentRegistry.offered
  lazy val agentRegistry: AgentRegistry^ = researching.agentRegistryWith(compileArticleWorkflow)
  lazy val lentTools: Mcp.Gate =
    LentTools(AgentGateway(runTokens, agentRegistry.contributions))

  private[server] def transport(base: NettyConfig): NettyConfig =
    val limit: BodyCap.Limit = BodyCap.Limit.lift.carried(uploadLimit)
    val refusal = BodyCap.Limit.refusal(limit, registry)
    val streamed = BodyCap.Limit.streamed
    val capped = BodyCap.installed(
      registry.documented(IngestOperations).map(BodyCap.Route.of(_, limit, refusal)) ++
        registry.documented(BundleOperations).map(BodyCap.Route.of(_, streamed, refusal)) :+
        BodyCap.Route.everything(limit, refusal)
    )
    val watched = log.departures(documented)
    base.initPipeline(config =>
      (pipeline, handler) =>
        capped(config)(pipeline, handler)
        watched(pipeline)
    )

  private[server] def documented: Vector[AnyEndpoint] =
    references.flatMap(_.endpoint)

  private[server] def references: Vector[OperationReference] =
    registry.references(InstanceOperations) ++
      registry.references(AboutOperations) ++
      registry.references(PluginsOperations) ++
      dataPart.references ++
      registry.references(PersonalOperations) ++
      registry.references(JobsOperations) ++
      registry.references(MaintenanceOperations) ++
      registry.references(RunOperations) ++
      registry.references(ManagerOperations) ++
      registry.references(ModelOperations)

  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    RouteShape.specificFirst(
      admitted[InstanceOperations](InstanceOperations, instanceHandlers) ++
        admitted[AboutOperations](AboutOperations, aboutHandlers) ++
        admitted[PluginsOperations](PluginsOperations, pluginsHandlers) ++
        dataPart.endpoints ++
        admitted[PersonalOperations](PersonalOperations, marksHandlers) ++
        admitted[JobsOperations](JobsOperations, jobsHandlers) ++
        admitted[MaintenanceOperations](MaintenanceOperations, maintenanceHandlers) ++
        admitted[RunOperations](RunOperations, runHandlers) ++
        admitted[ManagerOperations](ManagerOperations, managerHandlers) ++
        admitted[ModelOperations](ModelOperations, modelHandlers)
    )

  private[server] def tools: Vector[Tool] =
    registry.tools[InstanceOperations](InstanceOperations, Tool.Rendering.of(InstanceOperations)) ++
      registry.tools[AboutOperations](AboutOperations, Tool.Rendering.of(AboutOperations)) ++
      registry.tools[PluginsOperations](PluginsOperations, Tool.Rendering.of(PluginsOperations)) ++
      dataPart.tools ++
      registry.tools[PersonalOperations](PersonalOperations, Tool.Rendering.of(PersonalOperations)) ++
      registry.tools[JobsOperations](JobsOperations, Tool.Rendering.of(JobsOperations)) ++
      registry.tools[MaintenanceOperations](MaintenanceOperations, Tool.Rendering.of(MaintenanceOperations)) ++
      registry.tools[RunOperations](RunOperations, Tool.Rendering.of(RunOperations)) ++
      registry.tools[ManagerOperations](ManagerOperations, Tool.Rendering.of(ManagerOperations)) ++
      registry.tools[ModelOperations](ModelOperations, Tool.Rendering.of(ModelOperations))

  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    dataPart.servedWith(
      rest = endpoints,
      offered = tools,
      pages = registry.gatedMcp(
        lentTools,
        Mcp.About(name = info.name.shown, version = info.version.shown, path = Vector("mcp", "agent")),
        () => mcpLimits.current
      ) +: articleRoutes.endpoints.toVector
    )

object Composition:

  def spendingSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[SpendingConfig.Read]] =
    graph
      .node[SpendingConfig.Read](
        Plan.Name("agents.spending"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.budgets"), Plan.Key("histmersion.agents.providers"))
      )(building =>
        SpendingConfig
          .read(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.budgets"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def planSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[PlanRefresh.Settings]] =
    graph
      .node[PlanRefresh.Settings](
        Plan.Name("agents.plans"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.quota"), Plan.Key("histmersion.agents.providers"))
      )(building =>
        PlanConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.quota"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def stepLimits(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ModelStep.Limits]] =
    graph
      .node[ModelStep.Limits](Plan.Name("agents.step"), Vector.empty, Vector(Plan.Key("histmersion.agents.step")))(
        building =>
          StepConfig
            .limits(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.step"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def planProbe(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[PlanRefresh.Probe]] =
    graph
      .node[PlanRefresh.Probe](
        Plan.Name("agents.plans.probe"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.quota"), Plan.Key("histmersion.agents.doctor-timeout-seconds"))
      )(building =>
        PlanConfig
          .probe(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.quota"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def modelDefaults(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ModelSettings.Defaults]] =
    graph
      .node[ModelSettings.Defaults](
        Plan.Name("agents.models"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.roles"),
          Plan.Key("histmersion.agents.prices"),
          Plan.Key("histmersion.agents.allowances"),
          Plan.Key("histmersion.agents.quota")
        )
      )(building =>
        ModelSettingsConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.roles"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def goalPlanningInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, GoalPlanningWiring.Inputs] =
    for hot <- graph.node[GoalPlanning.Settings](
        Plan.Name("agents.goal-planning"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.plan"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        GoalPlanningConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.plan"))))
      )(using Hot.Release.nothing, outbound)
    yield GoalPlanningWiring.Inputs(Live.of(graph, hot))

  def enrichmentInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, EnrichmentWiring.Inputs] =
    for
      hot <- graph.node[EnrichSource.Settings](
        Plan.Name("agents.enrichment"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.enrich"),
          Plan.Key("histmersion.agents.verify"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        (for
          steps <- StepConfig.limits(building.config.resolved)
          limit <- RunWatchdogConfig.providerLimit(building.config.resolved)
          settings <- EnrichmentConfig.settings(building.config.resolved, steps, limit)
        yield settings).left.map(_ =>
          NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.enrich")))
        )
      )(using Hot.Release.nothing, outbound)
      placeholder <- graph.node[Geocode.PlaceholderMin](
        Plan.Name("agents.enrich-places"),
        Vector.empty,
        Vector(Plan.Key("histmersion.places.geocode-placeholder-min"))
      )(building =>
        EnrichmentConfig
          .placeholder(building.config.resolved)
          .left
          .map(_ =>
            NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.places.geocode-placeholder-min")))
          )
      )(using Hot.Release.nothing, outbound)
    yield EnrichmentWiring.Inputs(Live.of(graph, hot), Live.of(graph, placeholder))

  def acquisitionInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, AcquisitionWiring.Inputs] =
    for hot <- graph.node[AcquisitionSweep.Settings](
        Plan.Name("agents.acquisition-sweep"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.scheduler"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      ) { building =>
        (for
          steps <- StepConfig.limits(building.config.resolved)
          limit <- RunWatchdogConfig.providerLimit(building.config.resolved)
          settings <- AcquisitionWorkflowConfig.settings(building.config.resolved, steps, limit)
        yield settings).left.map(_ =>
          NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.scheduler")))
        )
      }(using Hot.Release.nothing, outbound)
    yield AcquisitionWiring.Inputs(Live.of(graph, hot))

  def researchWorkflowInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, ResearchWorkflowsWiring.Inputs] =
    for
      hot <- graph.node[InferFilter.Settings](
        Plan.Name("agents.infer-filter"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.infer-filter"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          read <- InferFilterConfig.read(root)
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
        yield read.settings(steps, limit)).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.infer-filter"))))
      )(using Hot.Release.nothing, outbound)
      review <- graph.node[ReviewArticle.Settings](
        Plan.Name("agents.review-article"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.review"),
          Plan.Key("histmersion.agents.verify"),
          Plan.Key("histmersion.limits"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
          read <- ReviewArticleConfig.read(root, steps, limit)
        yield read).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.review"))))
      )(using Hot.Release.nothing, outbound)
      compile <- graph.node[CompileArticle.Settings](
        Plan.Name("agents.compile-article"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.compile"),
          Plan.Key("histmersion.agents.verify"),
          Plan.Key("histmersion.limits"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
          read <- CompileArticleConfig.read(root, steps, limit)
        yield read).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.compile"))))
      )(using Hot.Release.nothing, outbound)
      propose <- graph.node[ProposeArticles.Settings](
        Plan.Name("agents.propose-articles"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.seed"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
          read <- ProposeArticlesConfig.read(root, steps, limit)
        yield read).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.seed"))))
      )(using Hot.Release.nothing, outbound)
    yield ResearchWorkflowsWiring.Inputs(
      Live.of(graph, hot),
      Live.of(graph, review),
      Live.of(graph, compile),
      Live.of(graph, propose)
    )
