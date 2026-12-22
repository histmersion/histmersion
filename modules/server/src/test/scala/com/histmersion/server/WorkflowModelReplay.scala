package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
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
import domain.automation.models.{
  Admissions,
  Budgets,
  Chain,
  ModelClients,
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
import kernel.Newtype
import operations.grant.Authorizer
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

final class WorkflowModelReplay(world: CurrencyWorkflowContract.World, clients: ModelClients)
    extends Assertions,
      SharedCapability:
  private val memory = SharedMemory()
  val ref: ModelRef = ModelRef(ModelRef.Provider("local"), ModelRef.Model("scripted"))
  private object Decimal extends Newtype[BigDecimal, Pure]:
    def amount: Budgets.Usd = Budgets.Usd.lift.carried(carry(BigDecimal(10)))
    def weight: ReservingClient.Weight =
      ReservingClient.Weight.lift.parsed(carry(BigDecimal("0.1"))).getOrElse(throw AssertionError("weight"))
  private val amount = Decimal.amount
  private val prices = value(Price.Spec.prices(Price.Spec("scripted=1/2")))
  val spending: ReservingClients.Settings = new ReservingClients.Settings:
    def spending: Either[Problems, Spending] = Right(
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
      )
    )
  private val admissions = Admissions.of(Vector.empty, Vector.empty)
  private val floors = value(PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")))
  private val pools = PlanPoolService.InMemory(memory.cell(PlanPoolService.Pools.none))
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
  private val chain = value(Chain.of(Vector(ref)))
  val selection: RunSelection = RunSelection(
    ModelSettingsService.InMemory(memory.cell(ModelSettings.none)),
    Live.fixed(
      ModelSettings.Defaults(
        Map(AgentRole.Extractor -> Right(chain), AgentRole.Planner -> Right(chain)),
        Set.empty,
        Right(Vector.empty),
        Right(prices)
      )
    ),
    ModelPicker(
      ReservingClients(clients, admissions, spending, None, world.clock),
      spending,
      admissions,
      plans,
      world.clock
    ),
    RunOptionsParser
  )

  def engine(program: RunProgram, composition: Composition^, authorizer: Authorizer): Engine^ =
    val tokens = RunTokens(world.clock, Random(71L), SharedState(Vector.empty))
    val programs = RunPrograms(
      Vector(program),
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] =
          Right(record.row.starter.getOrElse(Principal.Anonymous))
      ,
      composition.agentRegistry.contributions,
      authorizer,
      StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
      RunBudgetClients(clients, admissions, spending, world.clock, world.storage.journal),
      spending,
      RunWhole(Live.fixed(TestComposition.agentGeneration)),
      options = Some(RunOptionsParser)
    )
    Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      programs,
      world.clock,
      SharedMemory(),
      RunErrors(ServerAnswers(), RunServiceContract.ids(world.clock)),
      RunSupervisorFixture.watchdog
    )

  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

object WorkflowModelReplay:
  def pauseAfterNotes(program: RunProgram, control: Engine.Control): RunProgram = new RunProgram:
    def pipeline: RunJobs.Pipeline = program.pipeline
    def version: RunJobs.Version = program.version
    def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
        Creator
    ): Either[RunSteps.Halt, Unit] =
      val paused = new RunProgram.Models:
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
          val result = models.checked(definition, name, ref, question, raw, codec, retries, limit, allowed)(validate)
          if definition.name == AgentDefinition.EnrichNotes.name && result.isRight then
            control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
          result
      program.run(record, steps, paused)
