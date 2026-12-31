package com.histmersion
package server

import domain.automation.agents.{Checkpoint, Engine, Lease, RunService, RunState, RunSteps, StepState}
import domain.automation.models.{ModelClients, ModelRef, Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicInteger

abstract class RunRetryContract extends RunFailureContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)
  private def request: RunService.Request =
    RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("retry"), RunJobs.Document("{}"), RunJobs.Dry.Yes)

  private def codec: RunSteps.Codec[Unit] = new RunSteps.Codec[Unit]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] =
      Either.cond(output == Checkpoint.Output("null"), (), RunSteps.Feedback("expected null"))
    def write(value: Unit): Checkpoint.Output = Checkpoint.Output("null")

  private def details: RunSteps.Details = RunSteps.Details(
    model = Some(ModelRef.Wire("http:asked")),
    actualModel = Some(ModelRef.Wire("http:served")),
    usage = Usage(
      input = Usage.Tokens(1L),
      output = Usage.Tokens(2L),
      cacheRead = Usage.Tokens.none,
      cacheWrite = Usage.Tokens.none,
      reasoning = Usage.Tokens.none
    ),
    cost = Price.Usd.none,
    firstCallTokens = Some(Usage.Tokens(1L)),
    turns = None,
    trace = Vector.empty
  )

  test("admission stores the registered pipeline version instead of a caller-supplied version"):
    withJournal { (runs, leases, journal, clock) =>
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] = Some(RunJobs.Version(3))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          fail("admission must not execute a program")
      val engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
        RunSupervisorFixture.watchdog
      )
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("version:1"), Lease.Ttl(300L)))
      val supplied = request.modify(_.specification.version).setTo(Some(RunJobs.Version(99)))
      val queued = value(engine.start(lease, supplied))
      assertEquals(queued.row.specification.version, Some(RunJobs.Version(3)))
      assertEquals(value(runs.found(queued.row.id)).row.specification.version, Some(RunJobs.Version(3)))
    }

  test("a replacement holder continues attempts and replays the completed model call while staying dry"):
    withJournal { (runs, leases, journal, clock) =>
      val memory = SharedMemory()
      val control = memory.cell(Engine.Control())
      val calls = AtomicInteger(0)
      val codeCalls = AtomicInteger(0)
      val writes = AtomicInteger(0)
      val feedback = memory.cell(Vector.empty[RunSteps.Feedback])
      val checkpoint = codec
      val observed = details
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          steps
            .model(Checkpoint.Name("model"), checkpoint, StepState.MaxRetries(2)) { previous =>
              val _ = feedback.updateAndGet(_ :+ previous)
              val call = calls.incrementAndGet()
              control.get().request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
              Right(
                RunSteps
                  .Answered(
                    if call == 1 then Left(RunSteps.Feedback("reject at $.value")) else Right(()),
                    observed,
                    rejectedOutput = Option.when(call == 1)(Checkpoint.Output("{\"value\": 7}"))
                  )
              )
            }
            .flatMap(_ =>
              steps.code(Checkpoint.Name("write"), checkpoint) { writing =>
                val _ = codeCalls.incrementAndGet()
                writing.write(Checkpoint.Output("{\"change\": true}")) {
                  val _ = writes.incrementAndGet()
                  Right(())
                }(())
              }
            )
      def engine: Engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
        RunSupervisorFixture.watchdog
      )
      val first = engine
      val a = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:1"), Lease.Ttl(300L)))
      val queued = value(first.start(a, request))
      assertEquals(value(first.execute(a, queued.row.id, control.get())).state, RunState.Paused)
      assertEquals(calls.get(), 1)
      assertEquals(value(journal.attempts(queued.row.id)).map(_.checkpoint.state), Vector(StepState.Failed))
      assertEquals(
        value(journal.attempts(queued.row.id)).map(_.checkpoint.output),
        Vector(Checkpoint.Output("{\"value\": 7}"))
      )
      val second = engine
      val b = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:2"), Lease.Ttl(300L)))
      control.set(Engine.Control())
      val _ = value(second.control(b, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      assertEquals(value(second.execute(b, queued.row.id, control.get())).state, RunState.Paused)
      assertEquals(calls.get(), 2)
      assertEquals(codeCalls.get(), 0)
      val third = engine
      val c = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:3"), Lease.Ttl(300L)))
      control.set(Engine.Control())
      val _ = value(third.control(c, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      val done = value(third.execute(c, queued.row.id, control.get()))
      assertEquals(done.state, RunState.Done)
      assertEquals(done.row.dry, RunJobs.Dry.Yes)
      assertEquals(calls.get(), 2)
      assertEquals(codeCalls.get(), 1)
      assertEquals(writes.get(), 0)
      assertEquals(feedback.get(), Vector(RunSteps.Feedback.empty, RunSteps.Feedback.empty))
      assertEquals(
        value(journal.attempts(queued.row.id)).flatMap(_.error).map(RunSteps.Feedback.lift.carried(_)),
        Vector(RunSteps.Feedback("reject at $.value"))
      )
      val attempts = value(journal.attempts(queued.row.id))
      assertEquals(attempts.map(_.checkpoint.seq), Vector(Checkpoint.Seq(1), Checkpoint.Seq(1), Checkpoint.Seq(2)))
      assertEquals(attempts.map(_.attempt), Vector(StepState.Attempt(1), StepState.Attempt(2), StepState.Attempt(1)))
      assertEquals(attempts.last.wouldWrite, Some(Checkpoint.Output("[{\"change\": true}]")))
      val summary = value(journal.summaries(Vector(queued.row.id)))(queued.row.id)
      assertEquals(summary.usage.input, Usage.Tokens(2L))
      assertEquals(summary.usage.output, Usage.Tokens(4L))
      assertEquals(summary.models, Set(ModelRef.Wire("http:asked")))
    }

  test("a requested pause does not replace the completed or failed result of the final code step"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:final"), Lease.Ttl(300L)))
      val checkpoint = codec
      val refusal = NonEmptyVector.one(Engine.Refused.UnknownPipeline(RunJobs.Pipeline("absent")))
      Vector(RunJobs.Target("complete") -> RunState.Done, RunJobs.Target("failure") -> RunState.Failed).foreach {
        (target, expected) =>
          val control = Engine.Control()
          val workflows = new Engine.Workflows:
            def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
            def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
              steps.code(Checkpoint.Name("final"), checkpoint) { _ =>
                control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
                if record.row.target == RunJobs.Target("complete") then Right(()) else Left(refusal)
              }
          val engine = Engine(
            runs,
            journal,
            leases,
            workflows,
            clock,
            SharedMemory(),
            RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
            RunSupervisorFixture.watchdog
          )
          val queued = value(
            engine.start(
              lease,
              RunService.Request(RunJobs.Pipeline("scripted"), target, RunJobs.Document("{}"), RunJobs.Dry.No)
            )
          )
          assertEquals(value(engine.execute(lease, queued.row.id, control)).state, expected)
      }
    }

  test("a provider pause retains its failed attempt and usage before a replacement holder retries it"):
    withJournal { (runs, leases, journal, clock) =>
      val checkpoint = codec
      val observed = details
      val model = ModelRef(ModelRef.Provider("http"), ModelRef.Model("asked"))
      val original = NonEmptyVector.one(ModelClients.Problem.Limited(model, None))
      val calls = AtomicInteger(0)
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          steps.model(Checkpoint.Name("provider"), checkpoint, StepState.MaxRetries(2)) { _ =>
            if calls.incrementAndGet() == 1 then
              Right(
                RunSteps.Answered(
                  Left(RunSteps.Feedback("provider refused")),
                  observed,
                  Some(RunSteps.Halt.Pause(original))
                )
              )
            else Right(RunSteps.Answered(Right(()), observed))
          }
      def engine: Engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
        RunSupervisorFixture.watchdog
      )
      val first = engine
      val a = value(leases.takeOver(Lease.Name.agents, Lease.Owner("provider:1"), Lease.Ttl(300L)))
      val queued = value(first.start(a, request))
      assertEquals(value(first.execute(a, queued.row.id)).state, RunState.Paused)
      val failed = value(journal.attempts(queued.row.id))
      assertEquals(failed.map(_.attempt), Vector(StepState.Attempt(1)))
      assertEquals(failed.map(_.checkpoint.state), Vector(StepState.Failed))
      assertEquals(failed.map(_.usage), Vector(observed.usage))
      assert(failed.head.errorEntries.exists(_.shown.contains("http:asked")))
      assert(failed.head.error.exists(_.shown.contains("http:asked")))
      val second = engine
      val b = value(leases.takeOver(Lease.Name.agents, Lease.Owner("provider:2"), Lease.Ttl(300L)))
      val _ = value(second.control(b, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      assertEquals(value(second.execute(b, queued.row.id)).state, RunState.Done)
      assertEquals(calls.get(), 2)
      val attempts = value(journal.attempts(queued.row.id))
      assertEquals(attempts.map(_.attempt), Vector(StepState.Attempt(1), StepState.Attempt(2)))
      assertEquals(attempts.head, failed.head)
      assertEquals(value(journal.summaries(Vector(queued.row.id)))(queued.row.id).usage.output, Usage.Tokens(4L))
    }

  test("a final failed validation outranks a requested pause and cannot be resumed"):
    withJournal { (runs, leases, journal, clock) =>
      val memory = SharedMemory()
      val control = memory.cell(Engine.Control())
      val calls = AtomicInteger(0)
      val checkpoint = codec
      val observed = details
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          steps.model(Checkpoint.Name("model"), checkpoint, StepState.MaxRetries(1)) { _ =>
            val _ = calls.incrementAndGet()
            control.get().request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
            Right(RunSteps.Answered(Left(RunSteps.Feedback("reject at $.value")), observed))
          }
      def engine: Engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
        RunSupervisorFixture.watchdog
      )
      val first = engine
      val a = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:1"), Lease.Ttl(300L)))
      val queued = value(first.start(a, request))
      assertEquals(value(first.execute(a, queued.row.id, control.get())).state, RunState.Paused)
      val second = engine
      val b = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:2"), Lease.Ttl(300L)))
      control.set(Engine.Control())
      val _ = value(second.control(b, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      val failed = value(second.execute(b, queued.row.id, control.get()))
      assertEquals(failed.state, RunState.Failed)
      val third = engine
      val c = value(leases.takeOver(Lease.Name.agents, Lease.Owner("retry:3"), Lease.Ttl(300L)))
      control.set(Engine.Control())
      assert(third.control(c, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged).isLeft)
      assert(third.execute(c, queued.row.id, control.get()).isLeft)
      assert(failed.row.observed.error.exists(_.shown.contains("exhausted its validation retries: reject at $.value")))
      assertEquals(calls.get(), 2)
      assertEquals(
        value(journal.attempts(queued.row.id)).map(_.attempt),
        Vector(StepState.Attempt(1), StepState.Attempt(2))
      )
    }
