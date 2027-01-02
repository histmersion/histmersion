package com.histmersion
package server

import config.automation.{ApprovalConfig, FocusConfig, ManagersConfig, SchedulerConfig}
import domain.automation.activity.Timeline
import domain.automation.agents.{AgentStateService, RunTokens, ToolName}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.approvals.{ApprovalService, StoredProposals}
import domain.automation.focus.FocusService
import domain.automation.goals.{GoalControllers, GoalRecordService, GoalService, GoalsFile}
import domain.automation.managers.{ManagerService, ManagerState, ScheduleService}
import domain.automation.scheduler.SchedulerService
import domain.automation.subjects.{Approval, OpenWork, OpenWorkService, SubjectService, SubjectState}
import domain.automation.workflows.{ApprovalEffect, Flow, ManagerKindDefinition, ObjectiveProgress}
import domain.automation.worklists.QueueService
import operations.registry.Answers
import util.data.exchange.Carried
import util.database.{SharedMemory, SharedState}
import util.identity.{IdentityExchange, Ids}
import util.runtime.Live
import util.settings.{Access, Roles}

import org.ekrich.config.{Config, ConfigFactory}

import java.util.Random

object TestAgentsComposition:
  object Contributed:
    def none: AgentsComposition.Contributed = new AgentsComposition.Contributed:
      def approvalEffects: Vector[ApprovalEffect.Transactional] = Vector.empty
      def managerKinds: Vector[ManagerKindDefinition] = Vector.empty
      def objectives: Vector[ObjectiveProgress] = Vector.empty
      def offered: Vector[ToolName] = Vector.empty
      def flows: Vector[Flow] = Vector.empty
      def sites: Vector[Flow.Sited] = Vector.empty
      def goalTitles: GoalsFile.Titles = GoalsFile.Titles.none
      def goalLimits: GoalControllers.Limits =
        GoalControllers.Limits(page = GoalControllers.Limits.Size(50), most = GoalControllers.Limits.Size(500))

  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      contributed: AgentsComposition.Contributed = Contributed.none,
      answers: Answers = AgentsAnswers()
  ): AgentsComposition =
    val transactions: SharedMemory = SharedMemory()
    val clock = TestAgentDefaults.clock
    val goalState: SharedState[GoalService.State] = transactions.cell(GoalService.State.empty)
    val goalIdentity: IdentityExchange = IdentityExchange.InMemory(transactions.cell(IdentityExchange.State.empty))
    val goalSite: Carried.Site = Carried.Site(clock, Ids(clock, Random(97)), TestAgentDefaults.origin)
    val goals: GoalService = GoalService.InMemory(goalState, goalIdentity, goalSite)
    val queues: QueueService =
      QueueService.InMemory(
        transactions.cell(Vector.empty),
        Carried.Site(clock, Ids(clock, Random(89)), TestAgentDefaults.origin)
      )
    val managers: ManagerService =
      ManagerService.InMemory(transactions.cell(ManagerState.empty), ManagerService.Goals.over(goals), clock)
    val util: UtilComposition = TestUtilComposition(reference, trusted, trustedAs, answers = answers)
    val bundled: Config =
      ConfigFactory.parseString(reference).withFallback(ConfigFactory.parseString(TestAgentDefaults.bundled)).resolve()
    AgentsComposition(
      runs = RunsComposition(
        util = util,
        agentStates = AgentStateService.InMemory(transactions.cell(Map.empty), clock),
        agentStateLimits = Live.fixed(TestAgentDefaults.scratchLimits),
        agentGeneration = Live.fixed(TestAgentDefaults.agentGeneration),
        agentsAtStart = AgentGeneration.AtStart.Leave,
        runTokens = RunTokens(clock, Random(TestAgentDefaults.runTokenSeed), SharedState(Vector.empty)),
        toolResultCaps = Live.fixed(TestAgentDefaults.toolResultCaps),
        approvals = ApprovalService.InMemory(transactions, transactions.cell(Vector.empty), clock),
        approvalProposals = StoredProposals(),
        approvalSettings = Live.fixed(
          ApprovalConfig.read(bundled).fold(problem => throw AssertionError(problem.toString), _.settings)
        ),
        decisionModes = Live.fixed(Set.empty[Approval.Kind])
      ),
      clock = clock,
      subjects = SubjectService.InMemory(SharedState(SubjectState.empty)),
      openWork = OpenWorkService.InMemory(transactions.cell(OpenWork.Snapshot.empty)),
      queues = queues,
      goals = goals,
      goalRecords = GoalRecordService.InMemory(goalState, goalIdentity, goalSite),
      managerStore = Some(managers),
      scheduleStore = Some(ScheduleService.InMemory(transactions.cell(Vector.empty), transactions, managers, clock)),
      managersSettings = ManagersConfig.settings(bundled).toOption,
      focusStore = Some(FocusService.InMemory(transactions.cell(FocusService.State.empty), goals, queues, clock)),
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
