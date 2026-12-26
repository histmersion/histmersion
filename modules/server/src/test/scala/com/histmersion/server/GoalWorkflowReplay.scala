package com.histmersion
package server

import api.automation.goals.PlanAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
  Lease,
  RunAdmission,
  RunApprovals,
  RunModels,
  RunOptionsParser,
  RunPrograms,
  RunSelection,
  RunService,
  RunState,
  RunSteps,
  RunToken,
  RunTokens,
  StepAttempt,
  StepState,
  StepTokens,
  ToolName
}
import domain.automation.agents.generation.CanonicalFiles
import domain.automation.approvals.{
  ApprovalRunFacts,
  ApprovalService,
  ApprovalSettlement,
  DecisionState,
  RunApprovalStore,
  StoredProposals
}
import domain.automation.goals.{
  GoalPlanner,
  GoalPlanning,
  GoalPlanService,
  GoalPlanStorage,
  GoalRecordService,
  GoalsFile,
  PlanGoal
}
import domain.automation.models.{
  Budgets,
  JsonAnswer,
  Message,
  ModelClient,
  ModelClients,
  ModelRef,
  ModelStep,
  ModelTurn,
  PlanPool,
  Price,
  ReservingClient,
  ReservingClients,
  Spending,
  ToolLoop,
  Usage
}
import domain.automation.subjects.{Approval, Goal, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.acquisition.{Assessment, Discovery, Scholarly, Work, Worklist}
import domain.library.workflows.{GoalPlanningLookup, GoalPlanningServices, GoalPlanWorks}
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

object GoalWorkflowReplay extends Assertions:
  private object Text extends Newtype[String, Pure]:
    def message(text: String): Message.Text = Message.Text.lift.carried(carry(text))
    def output(text: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(text))
    def payload(text: String): ApprovalService.Payload = ApprovalService.Payload.lift.carried(carry(text))
  private given Creator = Creator.unrecorded
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  enum Start derives CanEqual:
    case Fresh, MasterPaused

  private def seeded(world: CurrencyWorkflowContract.World): Unit =
    val _ = value(
      world.records.put(
        CurrencyWorkflowContract.goal,
        GoalRecordService.Put(
          Goal.Title("A synthetic claim"),
          Goal.Status.Planned,
          None,
          Vector.empty,
          Vector.empty,
          start = None,
          end = None,
          parent = None
        )
      )
    )

  final class Rig(world: CurrencyWorkflowContract.World) extends SharedCapability:
    private val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    private val composition =
      TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    private val settings = Live.fixed(
      GoalPlanning.Settings(
        PlanGoal.Caps(
          subGoals = PlanGoal.Limit(3),
          queries = PlanGoal.Limit(5),
          works = PlanGoal.Limit(5),
          queryChars = PlanGoal.Limit(200)
        ),
        ModelStep.Limits(
          ToolLoop.Iteration(3),
          ToolLoop.MaxTokens(1024),
          ModelStep.Retries(1),
          ModelStep.Chars(60000),
          retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
        ),
        Duration.ofSeconds(30)
      )
    )
    val codecs: GoalPlanning.Codecs = GoalPlanStorage()
    val calls: SharedState[Vector[ModelTurn.Request]] = SharedState(Vector.empty[ModelTurn.Request])
    val selections: SharedState[Int] = SharedState(0)
    private val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("goal-fixture"))
    private val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val seen = calls.updateAndGet(_ :+ request)
          val text = if seen.size == 1 then """{"rationale":"","subGoals":[],"queries":[],"works":[]}"""
          else
            """{"rationale":"Check the evidence","subGoals":[{"slug":"zq-part","title":"A bounded part","notes":null,"tags":[]}],"queries":["synthetic claim","synthetic claim"],"works":[{"doi":"10.5555/zq.outside","why":"Read the evidence"}]}"""
          Right(
            ModelTurn(
              Some(Text.message(text)),
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              None,
              ModelTurn.ServedBy("fixture-served")
            )
          ))
      def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
      def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector(ref))
      def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
        Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
    private val selection = new GoalPlanner.Selection:
      def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, GoalPlanner.Selected] =
        val _ = selections.updateAndGet(_ + 1)
        Right(GoalPlanner.Selected(ref, None, Vector(OpenWork.Text("Use bounded evidence"))))
    private val scholarly = CurrencyWorkflowContract.planningUpstream
    private val discovery = Discovery(
      world.sources,
      scholarly,
      world.assessments,
      Discovery.Settings(
        Year(1900L),
        Scholarly.Limit(25),
        Scholarly.Limit(20),
        Scholarly.Limit(100),
        Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))
      )
    )
    private val program = GoalPlanning(
      GoalPlanningServices(
        world.goals,
        GoalPlanService(
          world.transaction,
          world.goals,
          world.records,
          GoalPlanWorks(world.sources, world.worklist, world.records, authorizer),
          world.clock
        ),
        GoalsFile.Titles.none,
        composition.search,
        StoredProposals(),
        world.queues,
        authorizer,
        world.clock
      ),
      GoalPlanner(
        world.goals,
        GoalPlanningLookup.identifiers,
        value(
          CanonicalFiles.bundledSource(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)
        ),
        GoalPlanner.answer(JsonAnswer.of[PlanAnswer](GoalPlanner.shape)),
        codecs,
        settings,
        selection,
        authorizer
      ),
      GoalPlanningLookup(discovery, authorizer, ServerAnswers()),
      codecs
    )
    private val price = value(Price.Spec.prices(Price.Spec("goal-fixture=0/0")))
    private val spending = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(
        Spending(
          Budgets(
            Budgets.Usd.lift.carried(Price.Usd.none),
            Budgets.Usd.lift.carried(Price.Usd.none),
            Budgets.PerRun(Budgets.Usd.lift.carried(Price.Usd.none), Usage.Tokens.none),
            ReservingClient.Weight.lift.carried(Price.Usd.none),
            Usage.Tokens.none
          ),
          Vector.empty,
          Vector.empty,
          price,
          PlanPool.Logins.plans
        )
      )
    private val tokens = RunTokens(world.clock, Random(71L), SharedState(Vector.empty))
    private val whole = new RunModels.Whole:
      def request(
          definition: AgentDefinition.Name,
          known: Vector[ToolName],
          offered: Vector[ToolName],
          token: Secret[RunToken.Text]
      ): ModelStep =
        ModelStep(None, known, Vector.empty, None, None)
    private val registered = AgentRegistry(
      composition.libraryAgentTools,
      composition.researchAgentTools,
      composition.approvalEffects,
      workflowDefinitions = Vector(GoalPlanning.definition),
      programs = Vector(program)
    )
    private val programs = RunPrograms(
      registered.programs,
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] = Right(Principal.Local)
      ,
      registered.contributions,
      authorizer,
      StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
      new RunPrograms.Clients:
        def forRun(record: RunService.Record): Either[Problems, ModelClients] = Right(clients)
      ,
      spending,
      whole,
      limits = new Live[ModelStep.Limits]:
        def current: ModelStep.Limits = settings.current.steps
      ,
      admission = RunAdmission.open,
      selection = RunSelection.single,
      options = Some(RunOptionsParser)
    )
    def engine: Engine = Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      programs,
      world.clock,
      SharedMemory(),
      RunErrors(ServerAnswers(), RunServiceContract.ids(world.clock)),
      RunSupervisorFixture.watchdog,
      approvals = Some(RunApprovalStore(world.approvals))
    )
    val lease: Lease =
      value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("goal:1"), Lease.Ttl(300L)))

  def verify(world: CurrencyWorkflowContract.World, dry: RunJobs.Dry, start: Start = Start.Fresh): Unit =
    seeded(world)
    val rig = Rig(world)
    import rig.{calls, engine, lease, selections}
    val first = engine
    val queued = value(
      first.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("plan-goal"),
          RunJobs.Target.lift.carried(CurrencyWorkflowContract.goal),
          RunJobs.Document("{}"),
          dry,
          starter = Some(Principal.Local)
        )
      )
    )
    assertEquals(queued.row.specification.targetKind, Some(RunJobs.TargetKind("goal")))
    assertEquals(queued.row.specification.goal, Some(RunJobs.Goal.lift.carried(CurrencyWorkflowContract.goal)))
    assertEquals(queued.row.specification.citekey, None)
    if start == Start.MasterPaused then
      masterProposal(world, lease, queued)
      val _ = value(first.control(lease, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
    val modelCalls = if start == Start.MasterPaused then 0 else 2
    val modelSelections = if start == Start.MasterPaused then 0 else 1
    val result = value(first.execute(lease, queued.row.id))
    assertEquals(calls.get().size, modelCalls)
    assertEquals(selections.get(), modelSelections)
    if start == Start.Fresh then
      assert(
        calls
          .get()
          .lastOption
          .exists(_.messages.exists {
            case Message.User(text) => text.shown.contains("rationale") && text.shown.contains("rejected by validation")
            case Message.Assistant(_, _) | Message.ToolResult(_, _, _) => false
          })
      )
    if dry == RunJobs.Dry.No then
      assertEquals(result.state, RunState.Waiting)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)), Vector.empty)
      assertEquals(value(world.goals.snapshot).goals.size, 1)
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      assertEquals(opened.state, DecisionState.Open)
      assert(opened.creator != Creator.unrecorded)
      val _ = value(
        world.approvals.decide(opened.id, ApprovalService.Decision.Approve, None)(
          ApprovalSettlement(StoredProposals(), Vector.empty, ServerAnswers())
        )(using Granted.ResearchWrite(Principal.Local), summon[Creator])
      )
      val restored = engine
      val _ = value(restored.resumeDue(lease))
      assertEquals(value(restored.execute(lease, queued.row.id)).state, RunState.Done)
      assertEquals(calls.get().size, modelCalls)
      assertEquals(selections.get(), modelSelections)
      assertEquals(value(world.goals.snapshot).goals.size, 2)
      val items = value(world.worklist.list(Worklist.Scope.All))
      assertEquals(items.size, 1)
      assert(items.forall(_.creator == opened.creator))
    else
      assertEquals(result.state, RunState.Done)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      assertEquals(value(world.goals.snapshot).goals.size, 1)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)), Vector.empty)
    val attempts = value(world.storage.journal.attempts(queued.row.id))
    if start == Start.MasterPaused then
      assertEquals(attempts.map(_.checkpoint.name.shown), Vector("load", "propose", "verify", "approve", "apply"))
      assertEquals(attempts.count(_.checkpoint.state == StepState.Failed), 0)
    else
      assertEquals(
        attempts.map(_.checkpoint.name.shown),
        Vector("load", "propose", "propose", "verify", "approve", "apply")
      )
      assertEquals(attempts.count(_.checkpoint.state == StepState.Failed), 1)

  def resumeWaitingByMaster(
      world: CurrencyWorkflowContract.World,
      stop: MasterWaitingRuns.Stop,
      onNext: ApprovalService.Decision = ApprovalService.Decision.Approve
  ): Unit =
    seeded(world)
    val rig = Rig(world)
    import rig.{calls, codecs, engine, lease, selections}
    val left = value(
      world.master.left(
        world.storage,
        world.approvals,
        lease,
        MasterWaitingRuns.Run(
          RunService.Request(
            RunJobs.Pipeline("plan-goal"),
            RunJobs.Target.lift.carried(CurrencyWorkflowContract.goal),
            RunJobs.Document("{}"),
            RunJobs.Dry.No,
            specification = RunJobs.Specification.empty
              .modify(_.version)
              .setTo(Some(RunJobs.Version(1)))
              .modify(_.targetKind)
              .setTo(Some(RunJobs.TargetKind("goal")))
              .modify(_.goal)
              .setTo(Some(RunJobs.Goal.lift.carried(CurrencyWorkflowContract.goal)))
              .modify(_.origin)
              .setTo(Some(RunJobs.Origin("manager")))
          ),
          masterLoaded :+ CurrencyWorkflowContract.Recorded(
            Checkpoint(Checkpoint.Seq(3), Checkpoint.Name("verify"), StepState.Done, Text.output(masterPlan)),
            StepAttempt.Kind.Code,
            None
          ),
          MasterWaitingRuns.Opened(
            Checkpoint.Seq(4),
            Approval.Kind("goal-plan"),
            Subject("zq-goal"),
            Text.payload(masterPlan)
          ),
          stop
        )
      )
    )
    val id = left.row.id
    val woken = stop match
      case MasterWaitingRuns.Stop.Woken(_, _)                                 => true
      case MasterWaitingRuns.Stop.Open | MasterWaitingRuns.Stop.Decided(_, _) => false
    assertEquals(left.state, if woken then RunState.Queued else RunState.Waiting)
    assertEquals(left.row.specification.version, Some(RunJobs.Version(1)))
    val opened = value(world.approvals.snapshot) match
      case Vector(only) => only
      case other        => fail(s"master's one approval, not ${other.size}")
    assertEquals(opened.proposed.seq, Some(Checkpoint.Seq(4)))
    assertEquals(opened.proposed.run, Some(ApprovalRunFacts.id(left)))
    value(StoredProposals().read(opened)) match
      case ApprovalService.Content.Plan(plan) =>
        assertEquals(plan.subGoals.map(_.slug), Vector(Subject("zq-part")))
        assertEquals(plan.works.map(_.doi), Vector(Subject("10.5555/zq.outside")))
      case ApprovalService.Content.Subject(_) | ApprovalService.Content.Source(_) => fail("a goal plan")
    val decision = stop.decided(onNext)
    if stop == MasterWaitingRuns.Stop.Open then
      val _ = value(engine.resumeDue(lease))
      assertEquals(value(world.storage.runs.found(id)).state, RunState.Waiting)
      assertEquals(value(world.storage.journal.attempts(id)).size, 3)
      val _ = value(
        world.approvals.decide(opened.id, decision, None)(
          ApprovalSettlement(StoredProposals(), Vector.empty, ServerAnswers())
        )(using Granted.ResearchWrite(Principal.Local), summon[Creator])
      )
    val restored = engine
    val _ = value(restored.resumeDue(lease))
    val done = value(restored.execute(lease, id))
    assertEquals(done.state, RunState.Done, done.row.observed.toString)
    assertEquals(calls.get().size, 0)
    assertEquals(selections.get(), 0)
    val settled = value(world.approvals.snapshot) match
      case Vector(only) => only
      case other        => fail(s"no second approval, not ${other.size}")
    assertEquals(settled.id, opened.id)
    val approved = decision == ApprovalService.Decision.Approve
    assertEquals(settled.state, if approved then DecisionState.Approved else DecisionState.Rejected)
    val attempts = value(world.storage.journal.attempts(id))
    assertEquals(attempts.map(_.checkpoint.name.shown), Vector("load", "propose", "verify", "approve", "apply"))
    assertEquals(
      attempts.map(_.checkpoint.seq),
      Vector(Checkpoint.Seq(1), Checkpoint.Seq(2), Checkpoint.Seq(3), Checkpoint.Seq(4), Checkpoint.Seq(5))
    )
    assertEquals(attempts.count(_.checkpoint.state == StepState.Done), 5)
    val approve = attempts.find(_.checkpoint.name.shown == "approve").getOrElse(fail("approve"))
    val recorded = codecs.decided.read(approve.checkpoint.output).fold(feedback => fail(feedback.toString), identity)
    assertEquals(recorded.approval, Some(opened.id))
    assertEquals(recorded.approved, RunApprovals.Approved.of(settled.state))
    stop match
      case MasterWaitingRuns.Stop.Decided(_, note) => assertEquals(recorded.note, Some(note))
      case MasterWaitingRuns.Stop.Woken(_, note)   => assertEquals(recorded.note, Some(note))
      case MasterWaitingRuns.Stop.Open             => assertEquals(recorded.note, None)
    val items = value(world.worklist.list(Worklist.Scope.All))
    if approved then
      assertEquals(
        value(world.goals.snapshot).goals.map(_.goal.slug).sorted,
        Vector(goalPart, CurrencyWorkflowContract.goal).sorted
      )
      assertEquals(items.size, 1)
      assert(items.forall(_.creator != Creator.unrecorded))
    else
      assertEquals(value(world.goals.snapshot).goals.map(_.goal.slug), Vector(CurrencyWorkflowContract.goal))
      assertEquals(items, Vector.empty)
    val _ = value(restored.resumeDue(lease))
    assertEquals(value(world.storage.journal.attempts(id)).size, 5)
    assertEquals(value(world.goals.snapshot).goals.size, if approved then 2 else 1)
    assertEquals(value(world.worklist.list(Worklist.Scope.All)).size, items.size)

  private def goalPart: Goal.Slug = Goal.Slug("zq-part")

  private def masterPlan: String =
    """{"dropped":[],"goal":"zq-goal","queries":["synthetic claim"],"rationale":"Check the evidence","subGoals":[{"notes":null,"slug":"zq-part","tags":[],"title":"A bounded part"}],"works":[{"authors":["Berger"],"citekey":null,"doi":"10.5555/zq.outside","inCorpus":false,"isOa":false,"title":"Zq outside study","why":"Read the evidence","year":2023}]}"""

  private def masterLoaded: Vector[CurrencyWorkflowContract.Recorded] = Vector(
    CurrencyWorkflowContract.Recorded(
      Checkpoint(
        Checkpoint.Seq.first,
        Checkpoint.Name("load"),
        StepState.Done,
        Checkpoint.Output(
          """{"children":[],"linked":[],"notes":null,"periodEnd":null,"periodStart":null,"queries":[],"regions":[],"slug":"zq-goal","tags":[],"tags0":[],"title":"A synthetic claim","topics":[]}"""
        )
      ),
      StepAttempt.Kind.Code,
      None
    ),
    CurrencyWorkflowContract.Recorded(
      Checkpoint(
        Checkpoint.Seq.after(Checkpoint.Seq.first),
        Checkpoint.Name("propose"),
        StepState.Done,
        Checkpoint.Output(
          """{"dropped":[],"queries":["synthetic claim"],"rationale":"Check the evidence","subGoals":[{"notes":null,"slug":"zq-part","tags":[],"title":"A bounded part"}],"works":[{"doi":"10.5555/zq.outside","why":"Read the evidence"}]}"""
        )
      ),
      StepAttempt.Kind.Model,
      Some(ModelRef.Wire("local:goal-fixture"))
    )
  )

  private def masterProposal(
      world: CurrencyWorkflowContract.World,
      lease: Lease,
      run: RunService.Record
  ): Unit =
    value(CurrencyWorkflowContract.pausedByMaster(world, lease, run, masterLoaded))
