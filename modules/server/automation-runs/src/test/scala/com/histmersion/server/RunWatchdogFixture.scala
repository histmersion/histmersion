package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  Checkpoint,
  DurableWorker,
  Engine,
  Lease,
  LeaseService,
  RunService,
  RunSteps,
  RunToken,
  RunTokens,
  RunWatchdog,
  StepJournal,
  StepState,
  StepTokens
}
import domain.automation.models.{ModelClient, Price, Usage}
import domain.automation.subjects.AgentRun
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.database.{SharedMemory, SharedState}
import util.http.Header
import util.jobs.RunJobs
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration
import java.util.{HexFormat, SplittableRandom}
import java.util.concurrent.atomic.AtomicInteger

import scala.caps.SharedCapability

final class RunWatchdogFixture(
    runs: RunService,
    leases: LeaseService,
    journal: StepJournal,
    clock: LeaseServiceContract.Moving,
    lease: Lease,
    pipeline: RunJobs.Pipeline = RunJobs.Pipeline("scripted")
) extends SharedCapability:
  private val memory = SharedMemory()
  private val counter = AtomicInteger()
  val processes: Vector[DurableWorkerContract.Process] =
    Vector(DurableWorkerContract.Process(), DurableWorkerContract.Process(), DurableWorkerContract.Process())
  def calls: Int = counter.get()
  val held: SharedState[Option[Lease]] = memory.cell(Some(lease))
  val offered: SharedState[Vector[RunToken.Offered]] = memory.cell(Vector.empty)
  val revoked: SharedState[Vector[Id[RunJobs.Row]]] = memory.cell(Vector.empty)
  val reported: SharedState[Vector[Problems]] = memory.cell(Vector.empty)
  private val activity: SharedState[Option[ModelClient.Progress]] = memory.cell(None)
  val policy: SharedState[RunWatchdog.Settings] = memory.cell(
    RunWatchdog.Settings(
      stall = Duration.ofMinutes(1),
      resume = Duration.ofMinutes(2),
      maximum = RunWatchdog.Maximum(2),
      heartbeat = Duration.ofSeconds(30),
      interruptedResume = Duration.ofMinutes(1)
    )
  )
  val grace: Live[Lease.Keeper.Grace] = Live.fixed(Lease.Keeper.Grace.of(Duration.ofSeconds(15)))
  val tokens = RunTokens(clock, SplittableRandom(7L), memory.cell(Vector.empty))
  private val predicted = SplittableRandom(7L)
  private val authorizer = Authorizer(new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
  private val stepTokens = StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60)))
  val revocation: RunToken.Revocation = new RunToken.Revocation:
    def revoked(run: Id[RunJobs.Row]): Unit =
      val _ = RunWatchdogFixture.this.revoked.updateAndGet(_ :+ run)
      stepTokens.revoked(run)
  val reporter: DurableWorker.Reporter = new DurableWorker.Reporter:
    def report(problems: Problems): Unit =
      val _ = reported.updateAndGet(_ :+ problems)
  private val codec = new RunSteps.Codec[Unit]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] =
      Either.cond(output == Checkpoint.Output("null"), (), RunSteps.Feedback("expected null"))
    def write(value: Unit): Checkpoint.Output = Checkpoint.Output("null")
  private val workflows: Engine.Workflows = new Engine.Workflows:
    def pipelines: Set[RunJobs.Pipeline] = Set(pipeline)
    def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
      steps.model(Checkpoint.Name("blocked"), codec, StepState.MaxRetries(0)) { _ =>
        val index = counter.getAndIncrement()
        val process = processes(index)
        activity.set(Some(steps.progress))
        stepTokens.scoped(
          Principal.Local,
          AgentDefinition.EnrichFindings.name,
          AgentRun.Step(StepTokens.run(record.row.id), AgentRun.Step.Name("blocked")),
          Duration.ofMinutes(5),
          steps.authority,
          RunToken.Tools.Definition
        ) { _ =>
          val bearer = RunWatchdogFixture.offered(predicted)
          val _ = offered.updateAndGet(_ :+ bearer)
          try process.run()
          catch case _: InterruptedException => ()
          Right(
            RunSteps.Answered(
              Right(()),
              RunSteps.Details(
                model = None,
                actualModel = None,
                Usage.none,
                Price.Usd.none,
                None,
                None,
                Vector.empty
              )
            )
          )
        }
      }
  private val settings = new Live[RunWatchdog.Settings]:
    def current: RunWatchdog.Settings = policy.get()
  val engine: Engine = Engine(
    runs,
    journal,
    leases,
    workflows,
    clock,
    memory,
    RunErrors(
      AgentsAnswers(),
      ids = RunServiceContract.ids(LeaseServiceContract.moving),
      wording = RunErrors.Wording.none
    ),
    settings
  )

  def signOfLife(): Unit = activity.get().foreach(_.beat())

object RunWatchdogFixture:
  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def offered(predicted: SplittableRandom): RunToken.Offered =
    val text = "Bearer hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(predicted.nextLong())).mkString
    RunToken.Text
      .presented(Header.Value.lift.carried(Text.of(text)))
      .map(RunToken.Offered.bearer)
      .getOrElse(throw IllegalStateException("the deterministic token was malformed"))
