package com.histmersion
package server

import config.automation.{AutoApprovalsConfig, AutopilotConfig, FocusConfig, ManagersConfig, SchedulerConfig}
import domain.automation.activity.{ActivityControllers, ActivityHandlers, Timeline}
import domain.automation.agents.{AgentDefinition, AgentRole, RunOptionsParser, RunSelection, ToolName}
import domain.automation.agents.generation.{
  AgentHandlers,
  AgentTreeControllers,
  BundledTrees,
  Canonical,
  CanonicalFiles,
  TreeGenerator
}
import domain.automation.approvals.{
  ApprovalControllers,
  ApprovalHandlers,
  ApprovalRunFacts,
  ApprovalService,
  DecisionState
}
import domain.automation.autopilot.{AutopilotGoals, AutopilotService, AutopilotUpkeep}
import domain.automation.focus.FocusService
import domain.automation.goals.{GoalControllers, GoalHandlers, GoalRecordService, GoalService, GoalsFile}
import domain.automation.managers.{ManagerService, ScheduleService, Supervisor}
import domain.automation.models.{
  Admissions,
  ModelPicker,
  PlanRefresh,
  PluginModelClients,
  PluginPlanReader,
  ReservingClients
}
import domain.automation.scheduler.{Pass, SchedulerControllers, SchedulerHandlers, SchedulerService}
import domain.automation.subjects.{Approval, OpenWorkService, SubjectService}
import domain.automation.workflows.{ApprovalEffect, ManagerKindDefinition, ObjectiveProgress}
import domain.automation.worklists.QueueService
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.plugins.PluginSet
import util.runtime.Live
import util.runtime.Response as StreamResponse
import api.automation.activity.ActivityOperations
import api.automation.agents.AgentOperations
import api.automation.approvals.ApprovalOperations
import api.automation.goals.GoalOperations
import api.automation.scheduler.SchedulerOperations
import api.kernel.operation.{Catalogue, Command, Operation}
import operations.registry.{Handlers, OperationReference, Tool}

import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.Clock

import scala.caps.SharedCapability

import domain.kernel.problem.{Outcome, Problem}

final class AgentsComposition(
    val runs: RunsComposition,
    private val clock: Clock,
    val subjects: SubjectService,
    val openWork: OpenWorkService,
    val queues: QueueService,
    val goals: GoalService,
    val goalRecords: GoalRecordService,
    val modelListening: PluginModelClients.Listening = PluginModelClients.Listening.Remote,
    val modelRuntimes: Option[PluginModelClients.Runtimes^] = None,
    val modelSpending: Option[ModelSpending] = None,
    val modelAdmissions: Option[Admissions] = None,
    val managerStore: Option[ManagerService] = None,
    val scheduleStore: Option[ScheduleService] = None,
    val managersSettings: Option[ManagersConfig.Settings] = None,
    val focusStore: Option[FocusService] = None,
    val schedulerStore: Option[SchedulerService.Store] = None,
    val schedulerSettings: Option[SchedulerConfig.Read] = None,
    val schedulerPoolCaps: Option[Map[Pass.Pool, Pass.Places]] = None,
    val focusSettings: Option[FocusConfig.Settings] = None,
    val autopilotStore: Option[AutopilotService] = None,
    val autopilotSettings: Option[AutopilotConfig.Settings] = None,
    val autoApprovalSettings: Option[AutoApprovalsConfig.Settings] = None,
    val autopilotUpkeep: Option[AutopilotUpkeep.Settings] = None,
    val activityLimits: Timeline.Limits,
    contributed: AgentsComposition.Contributed
) extends SharedCapability:
  export runs.{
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
  private[server] def options: NettySyncServerOptions = runs.options
  private[server] def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    runs.admitted(catalogue, handlers)
  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    runs.servedWith(rest = rest, offered = offered, pages = pages)
  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    runs.endpoints ++
      admitted[GoalOperations](GoalOperations, goalHandlers) ++
      admitted[SchedulerOperations](SchedulerOperations, schedulerHandlers) ++
      admitted[ApprovalOperations](ApprovalOperations, approvalHandlers) ++
      admitted[ActivityOperations](ActivityOperations, activityHandlers) ++
      admitted[AgentOperations](AgentOperations, agentHandlers)
  private[server] def tools: Vector[Tool] =
    runs.tools ++
      registry.tools[GoalOperations](GoalOperations, Tool.Rendering.of(GoalOperations)) ++
      registry.tools[SchedulerOperations](SchedulerOperations, Tool.Rendering.of(SchedulerOperations)) ++
      registry.tools[ApprovalOperations](ApprovalOperations, Tool.Rendering.of(ApprovalOperations)) ++
      registry.tools[ActivityOperations](ActivityOperations, Tool.Rendering.of(ActivityOperations)) ++
      registry.tools[AgentOperations](AgentOperations, Tool.Rendering.of(AgentOperations))
  private[server] def references: Vector[OperationReference] =
    runs.references ++
      registry.references(GoalOperations) ++
      registry.references(SchedulerOperations) ++
      registry.references(ApprovalOperations) ++
      registry.references(ActivityOperations) ++
      registry.references(AgentOperations)
  lazy val listing: Command.Listing = Command.Listing(
    runs.listing.commands ++
      registry.commands[GoalOperations](GoalOperations) ++
      registry.commands[SchedulerOperations](SchedulerOperations) ++
      registry.commands[ApprovalOperations](ApprovalOperations) ++
      registry.commands[ActivityOperations](ActivityOperations) ++
      registry.commands[AgentOperations](AgentOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    runs.requirements.all ++ GoalOperations.requirements ++ SchedulerOperations.requirements ++
      ApprovalOperations.requirements ++ ActivityOperations.requirements ++ AgentOperations.requirements
  )
  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = Vector.empty)
  private def approvalEffects: Vector[ApprovalEffect.Transactional] = contributed.approvalEffects
  private def managerKinds: Vector[ManagerKindDefinition] = contributed.managerKinds
  lazy val admissions: Admissions = modelAdmissions.getOrElse(Admissions.of(Vector.empty, Vector.empty))
  lazy val agentHandlers: AgentHandlers = AgentHandlers(agentTreeControllers, authorizer)
  lazy val agentTreeControllers: AgentTreeControllers = AgentTreeControllers(agentTrees)
  lazy val agentTrees: TreeGenerator =
    BundledTrees(agentGeneration, agentHomes, contributed.offered, clock, promptSource)
  lazy val approvalControllers: ApprovalControllers =
    val settings: Live[ApprovalService.Settings] = approvalSettings
    ApprovalControllers(
      approvals,
      approvalProposals,
      runStorage.fold(ApprovalService.Runs.unavailable)(storage => ApprovalRunFacts(storage.runs)),
      approvalEffects,
      approvalPolicy,
      new Live[ApprovalService.Limits]:
        def current: ApprovalService.Limits = settings.current.limits
      ,
      log.answers(answers),
      approvalOutlook,
      clock
    )
  lazy val approvalHandlers: ApprovalHandlers = ApprovalHandlers(approvalControllers, authorizer)
  lazy val approvalOutlook: ApprovalControllers.Outlook =
    (autopilotStore, autoApprovalSettings, focusStore, managerStore, runStorage) match
      case (Some(autopilot), Some(settings), Some(focus), Some(store), Some(storage)) =>
        ApprovalOutlook(
          ApprovalDigestTick.ManagerHolds(store, storage.runs),
          autopilot,
          AutopilotGoals(approvalProposals, goals, focus),
          settings.rules.unfinished
        )
      case _ => ApprovalControllers.Outlook.none
  def generateAgentTrees(): Unit =
    agentTreeControllers.started(agentsAtStart).foreach {
      case Right(generated) =>
        Logger.root.info(
          s"agent runtimes generated in ${generated.dir.shown}: ${generated.files.shown} file(s), " +
            s"${generated.written.shown} changed, ${generated.removed.shown} removed"
        )
      case Left(problems) => Logger.root.warn(s"agent runtimes not generated: ${problems.toString}")
    }
  lazy val housekeeping: Housekeeping = Housekeeping(
    Live.fixed(
      autopilotSettings.fold(Housekeeping.Every.never)(settings =>
        Housekeeping.Every(backup = settings.backupHours, lint = settings.lintHours)
      )
    )
  )
  lazy val managerDecisions: Supervisor.Approvals =
    val recorded: ApprovalService = approvals
    new Supervisor.Approvals:
      def decided(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided] =
        recorded
          .found(id)
          .map(record =>
            record.state match
              case DecisionState.Open     => ManagerKindDefinition.Decided.Open
              case DecisionState.Approved => ManagerKindDefinition.Decided.Approved
              case DecisionState.Rejected => ManagerKindDefinition.Decided.Rejected
              case DecisionState.Failed   => ManagerKindDefinition.Decided.Failed
          )
  lazy val modelChoice: Option[ModelChoiceWiring] = modelSpending match
    case Some(spending) =>
      val reader = PluginPlanReader(pluginModels, spending.probe, spending.plans, clock)
      val plans = PlanRefresh(spending.pools, reader, spending.plans, clock)
      val picker = ModelPicker(models, spending.settings, admissions, plans, spending.cooldowns, clock)
      Some(ModelChoiceWiring(plans, picker, RunSelection(spending.saved, spending.defaults, picker, RunOptionsParser)))
    case None => None
  lazy val modelStanding: ModelStandingCell = ModelStandingCell()
  lazy val modelStandingRefresh: ModelStandingCell.Refresh = modelChoice match
    case Some(choice) =>
      ModelStandingCell.Selected(choice.selection, modelStanding, schedulerPoolCaps.getOrElse(Map.empty))
    case None => ModelStandingCell.Refresh.unchanged
  lazy val models: ReservingClients =
    modelSpending match
      case Some(spending) => ReservingClients(pluginModels, admissions, spending.settings, None, clock)
      case None           =>
        ReservingClients(pluginModels, admissions, ReservingClients.Settings.unconfigured, None, clock)
  lazy val pluginModels: PluginModelClients =
    PluginModelClients(plugins, pluginGuard, pluginHttp, modelListening, modelRuntimes)
  def pinnedModels(pinned: PluginSet): PluginModelClients =
    PluginModelClients(Live.fixed(pinned), pluginGuard, pluginHttp, modelListening, modelRuntimes)
  lazy val promptSource: Canonical.Source = CanonicalFiles.reader(
    promptDirectories,
    AgentDefinition.bundled.flatMap(_.tools).distinct,
    AgentRole.values.toVector
  )
  lazy val scheduler: Either[Problems, Option[SchedulerService]] =
    (schedulerStore, schedulerSettings, managerStore) match
      case (Some(store), Some(read), Some(managers)) =>
        val kinds = managerKinds
        read
          .settings(kinds.flatMap(_.items).map(_.job).distinctBy(_.wire))
          .map(settings =>
            Some(
              store.service(
                SchedulerSnapshots(
                  managers,
                  runStorage.map(_.runs),
                  focusStore,
                  goals,
                  subjects,
                  contributed.objectives,
                  kinds,
                  clock,
                  Some(
                    SchedulerStanding(
                      admissions,
                      runStorage.map(_.journal),
                      managersSettings.flatMap(_.dailyCap),
                      clock
                    )
                  ),
                  modelStanding
                ),
                settings
              )
            )
          )
      case _ => Right(None)
  lazy val schedulerControllers: Option[SchedulerControllers] =
    (scheduler.toOption.flatten, focusStore, focusSettings) match
      case (Some(passes), Some(focus), Some(settings)) =>
        Some(
          SchedulerControllers(
            passes,
            focus,
            FocusFacts(goals, contributed.objectives),
            managerKinds.flatMap(_.items).map(_.job).distinctBy(_.wire),
            SchedulerControllers.Settings(
              max = settings.max,
              queueShown = settings.queueShown,
              stallDays = settings.stallDays,
              minSources = settings.minSources
            )
          )
        )
      case _ => None
  lazy val schedulerHandlers: SchedulerHandlers = SchedulerHandlers(schedulerControllers, authorizer)
  lazy val activityControllers: ActivityControllers =
    ActivityControllers(jobs, runStorage.map(_.runs), queues, approvals, activityLimits, clock)
  lazy val activityHandlers: ActivityHandlers = ActivityHandlers(activityControllers, authorizer)
  lazy val goalControllers: GoalControllers =
    GoalControllers(goals, goalRecords, queues, contributed.goalTitles, contributed.goalLimits)
  lazy val goalHandlers: GoalHandlers = GoalHandlers(goalControllers, authorizer)

object AgentsComposition:
  enum Unconfigured extends Problem derives CanEqual:
    case Scheduler

    def outcome: Outcome = Outcome.Unavailable

  trait Contributed extends SharedCapability:
    def approvalEffects: Vector[ApprovalEffect.Transactional]
    def managerKinds: Vector[ManagerKindDefinition]
    def objectives: Vector[ObjectiveProgress]
    def offered: Vector[ToolName]
    def goalTitles: GoalsFile.Titles
    def goalLimits: GoalControllers.Limits
