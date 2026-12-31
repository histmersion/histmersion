package com.histmersion
package server

import config.automation.StepConfig
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
  RunAdmission,
  RunOptionsParser,
  RunProgram,
  RunPrograms,
  RunSelection,
  RunService,
  RunSteps,
  RunToken,
  RunTokens,
  StepState,
  StepTokens,
  ToolName
}
import domain.automation.goals.GoalPlanning
import domain.automation.models.{
  Admissions,
  Budgets,
  Chain,
  ModelClients,
  ModelCooldownService,
  ModelPicker,
  ModelRef,
  ModelSettings,
  ModelSettingsService,
  PlanFloors,
  PlanPool,
  PlanPoolService,
  PlanRefresh,
  Price,
  ReservingClient,
  ReservingClients,
  Spending,
  ToolLoop,
  Usage
}
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.workflows.{AcquisitionSweep, CurrencyCheck, EnrichSource}
import kernel.Newtype
import operations.grant.Authorizer
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions
import org.ekrich.config.ConfigFactory

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

final class WorkflowModelReplay(
    world: CurrencyWorkflowContract.World,
    clients: ModelClients,
    configuration: WorkflowModelReplay.Configuration = WorkflowModelReplay.scripted
) extends Assertions,
      SharedCapability:
  private val memory = SharedMemory()
  val ref: ModelRef = configuration.reference
  val spending: ReservingClients.Settings = new ReservingClients.Settings:
    def spending: Either[Problems, Spending] = Right(configuration.spending)
  private val admissions =
    Admissions.of(configuration.spending.caps, configuration.spending.history(configuration.history))
  private val floors = value(PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")))
  val pools: PlanPoolService = PlanPoolService.InMemory(memory.cell(PlanPoolService.Pools.none))
  val saved: ModelSettingsService = ModelSettingsService.InMemory(memory.cell(configuration.saved))
  private val plans = PlanRefresh(
    pools,
    new PlanRefresh.Reader:
      def login(pool: PlanPool): PlanRefresh.Login = PlanRefresh.Login.Present
      def read(pool: PlanPool): Either[Problems, PlanRefresh.Taken] =
        throw AssertionError("local workflow fixtures do not probe a subscription")
    ,
    Live.fixed(
      PlanRefresh.Settings(
        claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
        chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
        default = PlanFloors.Floor(10),
        margin = PlanFloors.Floor(10),
        gap = PlanRefresh.Seconds(600L),
        poll = PlanRefresh.Seconds(60L),
        cooldown = PlanRefresh.Seconds(3600L)
      )
    ),
    world.clock
  )
  val selection: RunSelection = RunSelection(
    saved,
    Live.fixed(
      ModelSettings.Defaults(
        configuration.chains.map((role, chain) => role -> Right(chain)),
        configuration.fallthrough,
        Right(configuration.spending.allowances),
        Right(configuration.spending.prices)
      )
    ),
    ModelPicker(
      ReservingClients(clients, admissions, spending, None, world.clock),
      spending,
      admissions,
      plans,
      ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)),
      world.clock
    ),
    RunOptionsParser
  )

  def engine(program: RunProgram, composition: Composition^, authorizer: Authorizer): Engine^ =
    val tokens = RunTokens(world.clock, Random(71L), SharedState(Vector.empty))
    val registered = AgentRegistry(
      composition.libraryAgentTools,
      composition.researchAgentTools,
      composition.approvalEffects,
      workflowDefinitions = Vector(
        CurrencyCheck.definition,
        GoalPlanning.definition,
        EnrichSource.definition,
        AcquisitionSweep.definition
      ),
      programs = Vector(program)
    )
    val programs = RunPrograms(
      registered.programs,
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] =
          Right(record.row.starter.getOrElse(Principal.Anonymous))
      ,
      registered.contributions,
      authorizer,
      StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
      RunBudgetClients(clients, admissions, spending, world.clock, world.storage.journal),
      spending,
      RunWhole(Live.fixed(TestComposition.agentGeneration)),
      limits = Live.fixed(
        StepConfig
          .limits(ConfigFactory.parseString(LibraryOracleServer.bundled).resolve())
          .fold(error => fail(error.getMessage), identity)
      ),
      selection = selection,
      options = Some(RunOptionsParser),
      admission = RunAdmission.open
    )
    Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      programs,
      world.clock,
      SharedMemory(),
      RunErrors(ServerAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording()),
      RunSupervisorFixture.watchdog
    )

  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

object WorkflowModelReplay:
  final case class Configuration(
      reference: ModelRef,
      spending: Spending,
      chains: Map[AgentRole, Chain],
      fallthrough: Set[AgentRole],
      saved: ModelSettings,
      history: Vector[Spending.Step]
  )

  private object Decimal extends Newtype[BigDecimal, Pure]:
    def amount: Budgets.Usd = Budgets.Usd.lift.carried(carry(BigDecimal(10)))
    def weight: ReservingClient.Weight =
      ReservingClient.Weight.lift.parsed(carry(BigDecimal("0.1"))).getOrElse(throw AssertionError("weight"))

  def scripted: Configuration =
    val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("scripted"))
    val chain = Chain.of(Vector(ref)).fold(problems => throw AssertionError(problems.toString), identity)
    val prices = Price.Spec
      .prices(Price.Spec("scripted=1/2"))
      .fold(problems => throw AssertionError(problems.toString), identity)
    val amount = Decimal.amount
    Configuration(
      ref,
      Spending(
        Budgets(
          dailyUsd = amount,
          monthlyUsd = amount,
          Budgets.PerRun(amount, Usage.Tokens(400000L)),
          Decimal.weight,
          Usage.Tokens(1024L)
        ),
        Vector.empty,
        Vector.empty,
        prices,
        PlanPool.Logins.plans
      ),
      Map(AgentRole.Extractor -> chain, AgentRole.Planner -> chain),
      Set.empty,
      ModelSettings.none,
      Vector.empty
    )

  def pauseAfterNotes(program: RunProgram, control: Engine.Control): RunProgram = new RunProgram:
    def pipeline: RunJobs.Pipeline = program.pipeline
    def version: RunJobs.Version = program.version
    def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
        Creator
    ): Either[RunSteps.Halt, Unit] =
      val paused = new RunProgram.Models:
        def diagnosedFor[Ts <: Tuple, A, B](
            definition: AgentDefinition[Ts],
            role: AgentRole,
            name: Checkpoint.Name,
            ref: ModelRef,
            question: ToolLoop.Step[A],
            raw: RunSteps.Codec[A],
            codec: RunSteps.Codec[B],
            retries: StepState.MaxRetries,
            limit: Duration,
            allowed: Vector[ToolName]
        )(validate: (A, RunSteps.Round) -> Either[RunSteps.Rejection, B]): Either[RunSteps.Halt, B] =
          val result =
            models.diagnosedFor(definition, role, name, ref, question, raw, codec, retries, limit, allowed)(validate)
          if definition.name == AgentDefinition.EnrichNotes.name && result.isRight then
            control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
          result

        def checked[Ts <: Tuple, A, B](
            definition: AgentDefinition[Ts],
            name: Checkpoint.Name,
            ref: ModelRef,
            question: ToolLoop.Step[A],
            raw: RunSteps.Codec[A],
            codec: RunSteps.Codec[B],
            retries: StepState.MaxRetries,
            limit: Duration,
            allowed: Vector[ToolName]
        )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B] =
          checkedFor(
            definition,
            definition.role,
            name,
            ref,
            question,
            raw = raw,
            codec = codec,
            retries,
            limit,
            allowed
          )(validate)

        override def checkedFor[Ts <: Tuple, A, B](
            definition: AgentDefinition[Ts],
            role: AgentRole,
            name: Checkpoint.Name,
            ref: ModelRef,
            question: ToolLoop.Step[A],
            raw: RunSteps.Codec[A],
            codec: RunSteps.Codec[B],
            retries: StepState.MaxRetries,
            limit: Duration,
            allowed: Vector[ToolName]
        )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B] =
          val result =
            models.checkedFor(definition, role, name, ref, question, raw = raw, codec = codec, retries, limit, allowed)(
              validate
            )
          if definition.name == AgentDefinition.EnrichNotes.name && result.isRight then
            control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
          result

        def branch[Ts <: Tuple, A, B](
            definition: AgentDefinition[Ts],
            name: Checkpoint.Name,
            ref: ModelRef,
            question: ToolLoop.Step[A],
            raw: RunSteps.Codec[A],
            codec: RunSteps.Codec[B],
            retries: StepState.MaxRetries,
            limit: Duration,
            allowed: Vector[ToolName]
        )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): RunSteps.Branch[B]^ =
          models.branch(definition, name, ref, question, raw, codec, retries, limit, allowed)(validate)
      program.run(record, steps, paused)
