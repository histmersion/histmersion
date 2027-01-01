package com.histmersion
package server

import domain.automation.agents.{
  Checkpoint,
  DurableSupervisor,
  DurableWorker,
  Engine,
  Lease,
  LeaseService,
  RunService,
  RunSteps,
  RunSupervisor,
  RunToken,
  RunTokens,
  RunWatchdog,
  StepJournal,
  StepState,
  StepTokens
}
import domain.automation.models.{Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Signal}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}
import java.util.SplittableRandom
import java.util.concurrent.atomic.AtomicInteger

import scala.caps.SharedCapability

final class RunSupervisorFixture(runs: RunService, leases: LeaseService, journal: StepJournal, clock: Clock)(using
    Creator
) extends SharedCapability:
  private val memory = SharedMemory()
  val calls: SharedState[Vector[RunJobs.Target]] = memory.cell(Vector.empty)
  val reported: SharedState[Vector[Problems]] = memory.cell(Vector.empty)
  val replacement = Signal[Unit]()
  val process: DurableWorkerContract.Process = DurableWorkerContract.Process()
  val policy: SharedState[RunSupervisor.Settings] = memory.cell(
    RunSupervisor.Settings(
      RunSupervisor.Enabled.On,
      Lease.Ttl(30L),
      Lease.Keeper.Grace.of(Duration.ofSeconds(5)),
      Duration.ofSeconds(1),
      Engine.Width(1)
    )
  )
  private val codec = new RunSteps.Codec[Unit]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] =
      Either.cond(output == Checkpoint.Output("null"), (), RunSteps.Feedback("expected null"))
    def write(value: Unit): Checkpoint.Output = Checkpoint.Output("null")
  private val workflows: Engine.Workflows = new Engine.Workflows:
    def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
    def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
      val _ = calls.updateAndGet(_ :+ record.row.target)
      if record.row.target == RunJobs.Target("replacement") then
        replacement.complete(())
        Right(())
      else
        steps.model(Checkpoint.Name("blocked"), codec, StepState.MaxRetries(0)) { _ =>
          process.run()
          Right(
            RunSteps.Answered(
              Right(()),
              RunSteps.Details(model = None, actualModel = None, Usage.none, Price.Usd.none, None, None, Vector.empty)
            )
          )
        }
  val engine: Engine =
    Engine(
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
      RunSupervisorFixture.watchdog
    )
  private val ownerNumber = AtomicInteger()
  private val owners = new RunSupervisor.Owners:
    def fresh: Lease.Owner = RunSupervisorFixture.Owner.of(ownerNumber.incrementAndGet())
  private val settings = new Live[RunSupervisor.Settings]:
    def current: RunSupervisor.Settings = policy.get()
  private val reporter: DurableWorker.Reporter = new DurableWorker.Reporter:
    def report(problems: Problems): Unit =
      val _ = reported.updateAndGet(_ :+ problems)
  private val authorizer = Authorizer(new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
  private val tokens = RunTokens(clock, SplittableRandom(7L), memory.cell(Vector.empty))
  val supervisor: RunSupervisor = DurableSupervisor(
    engine,
    leases,
    owners,
    settings,
    StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
    reporter
  )

  def start(target: RunJobs.Target): Either[Problems, RunService.Record] =
    val result = supervisor.lease
      .toRight(NonEmptyVector.one(RunSupervisor.Refused.Stopped))
      .flatMap(lease => engine.start(lease, RunSupervisorFixture.request(target)))
    supervisor.awaken()
    result

object RunSupervisorFixture:
  def watchdog: Live[RunWatchdog.Settings] = Live.fixed(
    RunWatchdog.Settings(
      stall = Duration.ofDays(1),
      resume = Duration.ofMinutes(1),
      maximum = RunWatchdog.Maximum(3),
      heartbeat = Duration.ofSeconds(30),
      interruptedResume = Duration.ofMinutes(1)
    )
  )
  private object Owner extends Newtype[String, Pure]:
    private[RunSupervisorFixture] def of(number: Int): Lease.Owner =
      Lease.Owner.lift.carried(carry(s"instance:$number"))

  def request(target: RunJobs.Target): RunService.Request =
    RunService.Request(
      RunJobs.Pipeline("scripted"),
      target,
      RunJobs.Document("{}"),
      RunJobs.Dry.Yes,
      Some(Principal.Local)
    )
