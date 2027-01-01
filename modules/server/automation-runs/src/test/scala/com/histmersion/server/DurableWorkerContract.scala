package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  Checkpoint,
  DurableWorker,
  Engine,
  Lease,
  RunService,
  RunState,
  RunSteps,
  RunToken,
  RunTokens,
  StepState,
  StepTokens
}
import domain.automation.models.{Price, Usage}
import domain.automation.subjects.AgentRun
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedMemory
import util.http.Header
import util.jobs.RunJobs
import util.process.{Argument, Processes, Run, Streamed, Tool}
import util.runtime.{Live, Scope, Signal}
import util.storage.{Directory, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration
import java.util.{HexFormat, SplittableRandom}
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.util.Try

abstract class DurableWorkerContract extends StepJournalContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def codec: RunSteps.Codec[Unit] = new RunSteps.Codec[Unit]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] =
      Either.cond(output == Checkpoint.Output("null"), (), RunSteps.Feedback("expected null"))
    def write(value: Unit): Checkpoint.Output = Checkpoint.Output("null")

  test("Q3: expiry fences a delayed result and token, stops the process tree, and reconciles before resume"):
    stopped(DurableWorkerContract.Loss.Expired)

  test("Q3: closing a live tenure pauses after cleanup and refuses its successful late result"):
    stopped(DurableWorkerContract.Loss.Closed)

  test("the worker follows live width, keeps existing work on contraction and stops every owned run together"):
    withJournal { (runs, leases, journal, clock) =>
      val memory = SharedMemory()
      val lease = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl))
      val entered = AtomicInteger()
      val first = Signal[Unit]()
      val began = Signal[Unit]()
      val blocked = Signal[Unit]()
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          val number = entered.incrementAndGet()
          if number == 1 then first.complete(())
          if number == 2 then began.complete(())
          try
            val _ = blocked.await(Duration.ofSeconds(30))
          catch case _: InterruptedException => ()
          Right(())
      val engine = Engine(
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
      val queued = Vector.fill(3)(
        value(
          engine.start(
            lease,
            RunService.Request(
              RunJobs.Pipeline("scripted"),
              RunJobs.Target("fixture"),
              RunJobs.Document("{}"),
              RunJobs.Dry.Yes
            )
          )
        )
      )
      val revokedRuns = memory.cell(Vector.empty[Id[RunJobs.Row]])
      val revocation = new RunToken.Revocation:
        def revoked(run: Id[RunJobs.Row]): Unit =
          val _ = revokedRuns.updateAndGet(_ :+ run)
      val reported = memory.cell(Vector.empty[Problems])
      val capacity = memory.cell(Engine.Width(1))
      val width = new Live[Engine.Width]:
        def current: Engine.Width = capacity.get()
      val reporter = new DurableWorker.Reporter:
        def report(problems: Problems): Unit =
          val _ = reported.updateAndGet(_ :+ problems)
      Scope.supervised {
        val worker =
          DurableWorker(
            engine,
            summon[Scope],
            memory.cell(Some(lease)),
            revocation,
            reporter,
            Live.fixed(Lease.Keeper.Grace.of(Duration.ofSeconds(2))),
            width
          )
        worker.tick()
        assert(first.await(Duration.ofSeconds(15)).isDefined)
        assertEquals(
          queued.map(run => value(runs.found(run.row.id)).state),
          Vector(RunState.Running, RunState.Queued, RunState.Queued)
        )
        capacity.set(Engine.Width(2))
        worker.tick()
        assert(began.await(Duration.ofSeconds(15)).isDefined)
        capacity.set(Engine.Width(1))
        worker.tick()
        assertEquals(
          queued.map(run => value(runs.found(run.row.id)).state),
          Vector(RunState.Running, RunState.Running, RunState.Queued)
        )
        assertEquals(worker.stop(Lease.Keeper.Grace.of(Duration.ofSeconds(2))), Right(()))
        assertEquals(
          queued.map(run => value(runs.found(run.row.id)).state),
          Vector(RunState.Paused, RunState.Paused, RunState.Queued)
        )
        worker.tick()
        assertEquals(entered.get(), 2)
        assertEquals(revokedRuns.get().toSet, queued.take(2).map(_.row.id).toSet)
        assertEquals(reported.get(), Vector.empty)
      }
    }

  private def stopped(loss: DurableWorkerContract.Loss): Unit =
    withJournal { (runs, leases, journal, clock) =>
      val memory = SharedMemory()
      val tokens = RunTokens(clock, SplittableRandom(7L), memory.cell(Vector.empty))
      val authorizer = Authorizer(new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
      val work = DurableWorkerContract.Process()
      val offered = memory.cell(Option.empty[RunToken.Offered])
      val programs = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          steps.model(Checkpoint.Name("blocked"), codec, StepState.MaxRetries(0)) { _ =>
            val replay = SplittableRandom(7L)
            val text = "Bearer hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replay.nextLong())).mkString
            val bearer = RunToken.Text
              .presented(Header.Value.lift.carried(DurableWorkerContract.Text.of(text)))
              .map(RunToken.Offered.bearer)
              .getOrElse(fail("the deterministic token is malformed"))
            val _ = offered.updateAndGet(_ => Some(bearer))
            StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60)))
              .scoped(
                Principal.Local,
                AgentDefinition.EnrichFindings.name,
                AgentRun.Step(StepTokens.run(record.row.id), AgentRun.Step.Name("blocked")),
                Duration.ofMinutes(5),
                steps.authority,
                RunToken.Tools.Definition
              ) { _ =>
                try work.run()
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
      val engine = Engine(
        runs,
        journal,
        leases,
        programs,
        clock,
        memory,
        RunErrors(
          AgentsAnswers(),
          ids = RunServiceContract.ids(LeaseServiceContract.moving),
          wording = RunErrors.Wording.none
        ),
        RunSupervisorFixture.watchdog
      )
      val reported = memory.cell(Vector.empty[Problems])
      val reporter = new DurableWorker.Reporter:
        def report(problems: Problems): Unit =
          val _ = reported.updateAndGet(_ :+ problems)
      Scope.supervised {
        val heldA = memory.cell(Option.empty[Lease])
        val heldB = memory.cell(Option.empty[Lease])
        val revocation = StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60)))
        val grace = Lease.Keeper.Grace.of(Duration.ofSeconds(15))
        val workerA = DurableWorker(engine, summon[Scope], heldA, revocation, reporter, Live.fixed(grace))
        val workerB = DurableWorker(engine, summon[Scope], heldB, revocation, reporter, Live.fixed(grace))
        val first = Lease.Keeper(
          leases,
          LeaseServiceContract.A,
          LeaseServiceContract.Ttl,
          grace,
          workerA,
          memory.cell(None)
        )
        val second = Lease.Keeper(
          leases,
          LeaseServiceContract.B,
          LeaseServiceContract.Ttl,
          grace,
          workerB,
          memory.cell(None)
        )
        assertEquals(first.poll(), Right(Lease.Change.Gained))
        val lease = heldA.get().getOrElse(fail("the first worker was not resumed"))
        val queued = value(
          engine.start(
            lease,
            RunService.Request(
              RunJobs.Pipeline("scripted"),
              RunJobs.Target("fixture"),
              RunJobs.Document("{}"),
              RunJobs.Dry.Yes
            )
          )
        )
        workerA.tick()
        assert(work.began(), "the child process did not start")
        val bearer = offered.get().getOrElse(fail("the model did not issue a token"))
        assert(tokens.admitted(bearer, RunToken.Path.Shared).isRight)
        loss match
          case DurableWorkerContract.Loss.Expired =>
            clock.advance(31L)
            assert(tokens.admitted(bearer, RunToken.Path.Shared).isLeft)
            assertEquals(second.poll(), Right(Lease.Change.Gained))
            assertEquals(value(runs.found(queued.row.id)).state, RunState.Paused)
          case DurableWorkerContract.Loss.Closed => ()
        val stoppedAt = System.nanoTime()
        loss match
          case DurableWorkerContract.Loss.Expired => assertEquals(first.poll(), Right(Lease.Change.Lost))
          case DurableWorkerContract.Loss.Closed  => assertEquals(first.close(), Right(()))
        assert(Duration.ofNanos(System.nanoTime() - stoppedAt).compareTo(Duration.ofSeconds(15)) < 0)
        if loss == DurableWorkerContract.Loss.Closed then assertEquals(second.poll(), Right(Lease.Change.Gained))
        assert(heldB.get().isDefined)
        assert(leases.fenced(lease)(Right(())).isLeft)
        assert(work.dead(), "the child process survived lease loss")
        assert(heldA.get().isEmpty)
        assert(tokens.admitted(bearer, RunToken.Path.Shared).isLeft)
        assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
        assertEquals(value(runs.found(queued.row.id)).state, RunState.Paused)
        workerA.tick()
        assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
        assertEquals(reported.get(), Vector.empty)
        assertEquals(second.close(), Right(()))
      }
    }

object DurableWorkerContract:
  enum Loss derives CanEqual:
    case Expired, Closed

  private object Text extends Newtype[String, Pure]:
    private[DurableWorkerContract] def of(text: String): T = carry(text)

  final class Process extends Streamed.Watch[Unit]:
    private val pids: AtomicReference[Vector[Long]] = AtomicReference(Vector.empty)
    private val started = Signal[Unit]()

    def seen(line: Streamed.Line): Option[Unit] =
      line.shown.toLongOption.foreach { pid =>
        val seen = pids.updateAndGet(_ :+ pid)
        if seen.size == 2 then started.complete(())
      }
      None

    def began(): Boolean = started.await(Duration.ofSeconds(15)).isDefined

    def dead(): Boolean = pids.get().size == 2 && pids.get().forall { pid =>
      ProcessHandle
        .of(pid)
        .map(handle => Try(handle.onExit().get(5L, TimeUnit.SECONDS)).isSuccess || !handle.isAlive)
        .orElse(true)
    }

    def run(): Unit =
      val files = Files
        .mount(Location.Scratch, Root("target/lease-process"))
        .fold(problems => throw Problem.Raised(problems), identity)
      val answer = files.temporary {
        summon[Files].directory(Key.Root) {
          Processes
            .launching(Map.empty)
            .streamed(
              Streamed.Launch(
                Tool("/bin/sh"),
                Vector(Argument("-c"), Argument("sleep 300 & echo $$; echo $!; wait")),
                Vector.empty,
                Streamed.Input(""),
                Streamed.Closing.AfterInput,
                Streamed.Limits(
                  time = Run.Time(300000L),
                  output = Run.Output(1024),
                  diagnostics = Run.Output(1024),
                  drain = Run.Grace(1000L),
                  grace = Run.Grace(1000L)
                )
              ),
              summon[Directory],
              this
            )
        }
      }
      val _ = answer.fold(problems => throw Problem.Raised(problems), identity)
