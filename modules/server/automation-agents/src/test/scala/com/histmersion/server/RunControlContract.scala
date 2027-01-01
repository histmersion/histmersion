package com.histmersion
package server

import domain.automation.agents.{
  AgentRole,
  Checkpoint,
  DurableWorker,
  Engine,
  Lease,
  RunOptions,
  RunService,
  RunState,
  RunSteps,
  RunToken,
  StepState
}
import domain.automation.models.{Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Scope, Signal}

import hearth.kindlings.optics.syntax.*

import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

abstract class RunControlContract extends RunWatchdogContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def codec: RunSteps.Codec[Unit] = new RunSteps.Codec[Unit]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] =
      Either.cond(output == Checkpoint.Output("null"), (), RunSteps.Feedback("expected null"))
    def write(value: Unit): Checkpoint.Output = Checkpoint.Output("null")

  private def details: RunSteps.Details = RunSteps.Details(
    model = None,
    actualModel = None,
    Usage.none,
    Price.Usd.none,
    firstCallTokens = None,
    turns = None,
    Vector.empty
  )

  test("a workflow pause retains its reset across engine replacement and queues exactly when due"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("reset:1"), Lease.Ttl(300L)))
      val until = RunJobs.Stamp.after(RunJobs.Stamp.now(clock), Duration.ofSeconds(60))
      val calls = AtomicInteger()
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          if calls.incrementAndGet() == 1 then
            Left(RunSteps.Halt.Pause(NonEmptyVector.one(RunOptions.Refused.NoModel(AgentRole.Extractor)), Some(until)))
          else Right(())
      def engine: Engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(AgentsAnswers(), ids = RunServiceContract.ids(clock), wording = RunErrors.Wording.none),
        RunSupervisorFixture.watchdog
      )
      val first = engine
      val queued = value(first.start(lease, RunSupervisorFixture.request(RunJobs.Target("reset"))))
      val paused = value(first.execute(lease, queued.row.id))
      assertEquals(paused.state, RunState.Paused)
      assertEquals(paused.row.observed.resumeAt, Some(until))
      val restored = engine
      val _ = value(restored.resumeDue(lease))
      assertEquals(value(restored.pending), Vector.empty)
      clock.advance(59L)
      val _ = value(restored.resumeDue(lease))
      assertEquals(value(restored.pending), Vector.empty)
      assertEquals(calls.get(), 1)
      clock.advance(1L)
      val _ = value(restored.resumeDue(lease))
      assertEquals(value(restored.pending).map(_.row.id), Vector(queued.row.id))
      val _ = value(restored.resumeDue(lease))
      assertEquals(value(restored.pending).map(_.row.id), Vector(queued.row.id))
      val done = value(restored.execute(lease, queued.row.id))
      assertEquals(done.state, RunState.Done)
      assertEquals(done.row.observed.resumeAt, None)
      assertEquals(calls.get(), 2)
    }

  test("a person's in-flight pause keeps a returned model reset from scheduling automatic resume"):
    Vector[Problems](
      NonEmptyVector.one(RunOptions.Refused.NoModel(AgentRole.Extractor)),
      NonEmptyVector.one(Engine.Refused.Interrupted)
    ).foreach { problem =>
      withJournal { (runs, leases, journal, clock) =>
        val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("reset-control:1"), Lease.Ttl(300L)))
        val until = RunJobs.Stamp.after(RunJobs.Stamp.now(clock), Duration.ofSeconds(60))
        val began = Signal[Unit]()
        val release = Signal[Unit]()
        val workflows = new Engine.Workflows:
          def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
          def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
            began.complete(())
            if release.await(Duration.ofSeconds(15)).isEmpty then fail("the model reset was not released")
            Left(RunSteps.Halt.Pause(problem, Some(until)))
        val engine = Engine(
          runs,
          journal,
          leases,
          workflows,
          clock,
          SharedMemory(),
          RunErrors(AgentsAnswers(), ids = RunServiceContract.ids(clock), wording = RunErrors.Wording.none),
          RunSupervisorFixture.watchdog
        )
        val request = RunSupervisorFixture
          .request(RunJobs.Target("held-reset"))
          .modify(_.specification.origin)
          .setTo(Some(RunJobs.Origin("manager")))
        val queued = value(engine.start(lease, request))
        Scope.supervised {
          val running = Scope.fork(engine.execute(lease, queued.row.id))
          assert(began.await(Duration.ofSeconds(15)).isDefined)
          val _ = value(engine.control(lease, queued.row.id, Engine.Action.Pause, Engine.Budget.unchanged))
          release.complete(())
          assertEquals(value(running.join()).state, RunState.Paused)
        }
        assertEquals(value(runs.found(queued.row.id)).row.observed.resumeAt, None)
        clock.advance(60L)
        val _ = value(engine.resumeDue(lease))
        assertEquals(value(engine.pending), Vector.empty)
      }
    }

  test("queued pause, budgeted resume and cancellation preserve immutable run context and reject terminal control"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("control:1"), Lease.Ttl(300L)))
      val context = RunSupervisorFixture(runs, leases, journal, clock)
      val initial = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("replacement"))))
      val paused = value(context.engine.control(lease, initial.row.id, Engine.Action.Pause, Engine.Budget.unchanged))
      assertEquals(paused.state, RunState.Paused)
      val entry = DataOracle
        .json(paused.row.observed.error.getOrElse(fail("no pause error")).shown)
        .asArray
        .getOrElse(fail("no pause entries"))
        .head
      val why = DataOracle.field(DataOracle.field(entry, "data"), "why")
      assertEquals(DataOracle.text(why, "case"), "Unstarted")
      assertEquals(context.engine.pending, Right(Vector.empty))
      val resumed = value(
        context.engine.control(
          lease,
          initial.row.id,
          Engine.Action.Resume,
          Engine.Budget(usd = None, tokens = Some(RunJobs.BudgetTokens(7000L)))
        )
      )
      assertEquals(resumed.state, RunState.Queued)
      assertEquals(resumed.row.specification.budgetTokens, Some(RunJobs.BudgetTokens(7000L)))
      assertEquals(resumed.row.dry, RunJobs.Dry.Yes)
      assertEquals(resumed.row.creator, initial.row.creator)
      assertEquals(resumed.row.starter, Some(Principal.Local))
      assertEquals(resumed.row.observed.error, None)
      val done = value(context.engine.execute(lease, initial.row.id))
      assertEquals(done.state, RunState.Done)
      Engine.Action.values.foreach { action =>
        assert(context.engine.control(lease, done.row.id, action, Engine.Budget.unchanged).isLeft)
        assertEquals(runs.found(done.row.id), Right(done))
      }
      val queued = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("cancelled"))))
      val cancelled = value(context.engine.control(lease, queued.row.id, Engine.Action.Cancel, Engine.Budget.unchanged))
      assertEquals(cancelled.state, RunState.Cancelled)
      assertEquals(journal.attempts(cancelled.row.id), Right(Vector.empty))
      val waiting = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("waiting"))))
      val _ = value(runs.transition(lease, waiting.row.id, expected = RunState.Queued, to = RunState.Running))
      val _ = value(runs.transition(lease, waiting.row.id, expected = RunState.Running, to = RunState.Waiting))
      assertEquals(
        value(context.engine.control(lease, waiting.row.id, Engine.Action.Cancel, Engine.Budget.unchanged)).state,
        RunState.Cancelled
      )
      val unknown = value(
        runs.start(
          lease,
          RunSupervisorFixture.request(RunJobs.Target("unknown")).modify(_.pipeline).setTo(RunJobs.Pipeline("unknown"))
        )
      )
      val unsupported = value(runs.transition(lease, unknown.row.id, expected = RunState.Queued, to = RunState.Paused))
      assert(context.engine.control(lease, unknown.row.id, Engine.Action.Resume, Engine.Budget.unchanged).isLeft)
      assertEquals(runs.found(unknown.row.id), Right(unsupported))
    }

  test("a requested pause checkpoints the in-flight model and resume never repeats that completed call"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("control:1"), Lease.Ttl(300L)))
      val began = Signal[Unit]()
      val release = Signal[Unit]()
      val calls = AtomicInteger()
      val continued = AtomicInteger()
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          steps
            .model(Checkpoint.Name("held"), codec, StepState.MaxRetries(0)) { _ =>
              val _ = calls.incrementAndGet()
              began.complete(())
              if release.await(Duration.ofSeconds(15)).isEmpty then fail("the paused call was not released")
              Right(RunSteps.Answered(Right(()), details))
            }
            .flatMap { _ =>
              steps.code(Checkpoint.Name("continued"), codec) { _ =>
                val _ = continued.incrementAndGet()
                Right(())
              }
            }
      val engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(
          AgentsAnswers(),
          ids = RunServiceContract.ids(LeaseServiceContract.moving),
          wording = RunErrors.Wording.none
        ),
        RunSupervisorFixture.watchdog
      )
      val initial = value(engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("held"))))
      Scope.supervised {
        val running = Scope.fork(engine.execute(lease, initial.row.id))
        assert(began.await(Duration.ofSeconds(15)).isDefined)
        val requested = value(engine.control(lease, initial.row.id, Engine.Action.Pause, Engine.Budget.unchanged))
        assertEquals(requested.state, RunState.Running)
        assertEquals(continued.get(), 0)
        release.complete(())
        assertEquals(value(running.join()).state, RunState.Paused)
      }
      val paused = value(runs.found(initial.row.id))
      val error = DataOracle
        .json(paused.row.observed.error.getOrElse(fail("no requested-pause error")).shown)
        .asArray
        .getOrElse(fail("no requested-pause entries"))
        .head
      assertEquals(DataOracle.text(error, "text"), "requested: paused on request")
      assertEquals(value(journal.attempts(initial.row.id)).map(_.checkpoint.state), Vector(StepState.Done))
      assertEquals(calls.get(), 1)
      assertEquals(continued.get(), 0)
      val _ = value(engine.control(lease, initial.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      assertEquals(value(engine.execute(lease, initial.row.id)).state, RunState.Done)
      assertEquals(calls.get(), 1)
      assertEquals(continued.get(), 1)
    }

  test("cancel revokes the active token before process cleanup and its successful late answer cannot checkpoint"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("control:1"), Lease.Ttl(300L)))
      val context = RunWatchdogFixture(runs, leases, journal, clock, lease)
      val initial = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("blocked"))))
      Scope.supervised {
        val worker = DurableWorker(
          context.engine,
          summon[Scope],
          context.held,
          context.revocation,
          context.reporter,
          context.grace
        )
        worker.tick()
        assert(context.processes(0).began())
        val offered = context.offered.get().head
        assert(context.tokens.admitted(offered, RunToken.Path.Shared).isRight)
        assertEquals(
          value(context.engine.control(lease, initial.row.id, Engine.Action.Cancel, Engine.Budget.unchanged)).state,
          RunState.Running
        )
        assert(context.tokens.admitted(offered, RunToken.Path.Shared).isLeft)
        worker.tick()
        assert(context.processes(0).dead())
        assert(context.tokens.admitted(offered, RunToken.Path.Shared).isLeft)
        assertEquals(value(runs.found(initial.row.id)).state, RunState.Cancelled)
        assertEquals(journal.attempts(initial.row.id), Right(Vector.empty))
        assertEquals(context.revoked.get(), Vector(initial.row.id))
        value(worker.stop(context.grace.current))
        assertEquals(context.reported.get(), Vector.empty)
      }
    }

  test("an expired holder cannot change a queued run through any control"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("control:1"), Lease.Ttl(30L)))
      val context = RunSupervisorFixture(runs, leases, journal, clock)
      val initial = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("held"))))
      clock.advance(31L)
      Engine.Action.values.foreach { action =>
        assert(context.engine.control(lease, initial.row.id, action, Engine.Budget.unchanged).isLeft)
        assertEquals(runs.found(initial.row.id), Right(initial))
      }
      assertEquals(context.calls.get(), Vector.empty)
    }
