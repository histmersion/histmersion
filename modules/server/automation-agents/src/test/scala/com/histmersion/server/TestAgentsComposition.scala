package com.histmersion
package server

import config.automation.{ApprovalConfig, FocusConfig, ManagersConfig, SchedulerConfig}
import domain.automation.activity.Timeline
import domain.automation.agents.{AgentStateService, RunTokens, Scratch, ToolName, ToolResultCap}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.approvals.{ApprovalService, StoredProposals}
import domain.automation.focus.FocusService
import domain.automation.goals.{GoalControllers, GoalRecordService, GoalService, GoalsFile}
import domain.automation.managers.{ManagerService, ManagerState, ScheduleService}
import domain.automation.scheduler.SchedulerService
import domain.automation.subjects.{Approval, OpenWork, OpenWorkService, SubjectService, SubjectState}
import domain.automation.workflows.{ApprovalEffect, ManagerKindDefinition, ObjectiveProgress}
import domain.automation.worklists.QueueService
import operations.registry.Answers
import util.data.exchange.Carried
import util.database.{SharedMemory, SharedState}
import util.identity.{IdentityExchange, Ids}
import util.runtime.Live
import util.settings.{Access, Roles}

import org.ekrich.config.{Config, ConfigFactory}

import java.time.Clock
import java.util.Random

object TestAgentsComposition:
  object Contributed:
    def none: AgentsComposition.Contributed = new AgentsComposition.Contributed:
      def approvalEffects: Vector[ApprovalEffect.Transactional] = Vector.empty
      def managerKinds: Vector[ManagerKindDefinition] = Vector.empty
      def objectives: Vector[ObjectiveProgress] = Vector.empty
      def offered: Vector[ToolName] = Vector.empty
      def goalTitles: GoalsFile.Titles = GoalsFile.Titles.none
      def goalLimits: GoalControllers.Limits =
        GoalControllers.Limits(page = GoalControllers.Limits.Size(50), most = GoalControllers.Limits.Size(500))

  final class Goals(transactions: SharedMemory):
    val state: SharedState[GoalService.State] = transactions.cell(GoalService.State.empty)
    private val identity: IdentityExchange = IdentityExchange.InMemory(transactions.cell(IdentityExchange.State.empty))
    private val site: Carried.Site =
      Carried.Site(TestAgentDefaults.clock, Ids(TestAgentDefaults.clock, Random(97)), TestAgentDefaults.origin)
    def service: GoalService = GoalService.InMemory(state, identity, site)
    def records: GoalRecordService = GoalRecordService.InMemory(state, identity, site)
    val managers: ManagerService =
      ManagerService.InMemory(
        transactions.cell(ManagerState.empty),
        ManagerService.Goals.over(service),
        TestAgentDefaults.clock
      )

  def bundled(reference: String): Config =
    ConfigFactory.parseString(reference).withFallback(ConfigFactory.parseString(TestAgentDefaults.bundled)).resolve()

  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      contributed: AgentsComposition.Contributed = Contributed.none,
      answers: Answers = AgentsAnswers(),
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty))
  ): AgentsComposition =
    val transactions: SharedMemory = SharedMemory()
    of(
      TestUtilComposition(reference, trusted, trustedAs, answers = answers),
      bundled(reference),
      transactions,
      Goals(transactions)
    )(subjects = subjects, contributed = contributed)

  def of(util: UtilComposition, bundled: Config, transactions: SharedMemory, goals: Goals)(
      compositionClock: Clock = TestAgentDefaults.clock,
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty)),
      contributed: AgentsComposition.Contributed = Contributed.none,
      queues: QueueService = QueueService.InMemory(
        transactions.cell(Vector.empty),
        Carried.Site(TestAgentDefaults.clock, Ids(TestAgentDefaults.clock, Random(89)), TestAgentDefaults.origin)
      ),
      goalService: GoalService = goals.service,
      goalRecords: GoalRecordService = goals.records,
      agentStates: AgentStateService =
        AgentStateService.InMemory(transactions.cell(Map.empty), TestAgentDefaults.clock),
      agentStateLimits: Scratch.Limits = TestAgentDefaults.scratchLimits,
      agentGeneration: AgentGeneration = TestAgentDefaults.agentGeneration,
      agentsAtStart: AgentGeneration.AtStart = AgentGeneration.AtStart.Leave,
      runTokens: RunTokens =
        RunTokens(TestAgentDefaults.clock, Random(TestAgentDefaults.runTokenSeed), SharedState(Vector.empty)),
      toolResultCaps: ToolResultCap = TestAgentDefaults.toolResultCaps,
      decisionModes: Set[Approval.Kind] = Set.empty[Approval.Kind]
  ): AgentsComposition =
    val clock: Clock = TestAgentDefaults.clock
    AgentsComposition(
      runs = RunsComposition(
        util = util,
        agentStates = agentStates,
        agentStateLimits = Live.fixed(agentStateLimits),
        agentGeneration = Live.fixed(agentGeneration),
        agentsAtStart = agentsAtStart,
        runTokens = runTokens,
        toolResultCaps = Live.fixed(toolResultCaps),
        approvals = ApprovalService.InMemory(transactions, transactions.cell(Vector.empty), clock),
        approvalProposals = StoredProposals(),
        approvalSettings = Live.fixed(
          ApprovalConfig.read(bundled).fold(problem => throw AssertionError(problem.toString), _.settings)
        ),
        decisionModes = Live.fixed(decisionModes)
      ),
      clock = compositionClock,
      subjects = subjects,
      openWork = OpenWorkService.InMemory(transactions.cell(OpenWork.Snapshot.empty)),
      queues = queues,
      goals = goalService,
      goalRecords = goalRecords,
      managerStore = Some(goals.managers),
      scheduleStore =
        Some(ScheduleService.InMemory(transactions.cell(Vector.empty), transactions, goals.managers, clock)),
      managersSettings = ManagersConfig.settings(bundled).toOption,
      focusStore = Some(FocusService.InMemory(transactions.cell(FocusService.State.empty), goalService, queues, clock)),
      schedulerStore =
        Some(SchedulerService.InMemory.store(transactions.cell(Option.empty[SchedulerService.Chosen]), clock)),
      schedulerSettings = SchedulerConfig
        .read(
          ConfigFactory
            .parseString("histmersion.agents.scheduler { type-weights = \"\", type-priorities = \"\" }")
            .withFallback(bundled)
            .resolve()
        )
        .toOption,
      focusSettings = FocusConfig.settings(bundled).toOption,
      activityLimits = Timeline.Limits(standard = Timeline.Limit(30), most = Timeline.Limit(500)),
      contributed = contributed
    )
