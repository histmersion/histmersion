package com.histmersion
package server

import domain.automation.agents.{
  Checkpoint,
  Engine,
  Lease,
  RunFault,
  RunService,
  RunState,
  RunSteps,
  StepAttempt,
  StepState
}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicInteger

abstract class RunFailureContract extends RunStorageJsonContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def request: RunService.Request =
    RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("failure"), RunJobs.Document("{}"), RunJobs.Dry.No)

  private def codec: RunSteps.Codec[Unit] = new RunSteps.Codec[Unit]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] =
      Either.cond(output == Checkpoint.Output("null"), (), RunSteps.Feedback("expected null"))
    def write(value: Unit): Checkpoint.Output = Checkpoint.Output("null")

  test("a code refusal rolls owner writes back, records failure, retries once and then replays"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("failure:1"), Lease.Ttl(300L)))
      val queued = value(runs.start(lease, request))
      val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val memory = SharedMemory()
      val errors = RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none)
      def steps: RunSteps =
        RunSteps(running, lease, runs, journal, leases, clock, memory.cell(Checkpoint.Seq.first), errors)
      val refusal = NonEmptyVector.one(Engine.Refused.UnknownPipeline(RunJobs.Pipeline("absent")))
      val refused = steps.code(Checkpoint.Name("code"), codec) { _ =>
        runs
          .observed(lease, running.row.id)(_.modify(_.progress).setTo(Some(RunJobs.Progress("uncommitted"))))(using
            Creator.unrecorded
          )
          .flatMap(_ => Left(refusal))
      }
      assertEquals(refused, Left(RunSteps.Halt.Fail(refusal)))
      assertEquals(runs.found(running.row.id), Right(running))
      val failed = value(journal.attempts(running.row.id))
      assertEquals(failed.map(_.checkpoint.state), Vector(StepState.Failed))
      assertEquals(failed.flatMap(_.error), Vector(StepAttempt.Error("no registered run program for 'absent'")))
      val calls = AtomicInteger(0)
      val first = steps.code(Checkpoint.Name("code"), codec) { _ =>
        val _ = calls.incrementAndGet()
        Right(())
      }
      assertEquals(first, Right(()))
      val replay = steps.code(Checkpoint.Name("code"), codec) { _ =>
        val _ = calls.incrementAndGet()
        Right(())
      }
      assertEquals(replay, Right(()))
      assertEquals(calls.get(), 1)
      assertEquals(
        value(journal.attempts(running.row.id)).map(_.attempt),
        Vector(StepState.Attempt(1), StepState.Attempt(2))
      )
    }

  test("a code exception rolls owner writes back and stores its logged fault id in the failed attempt"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("failure:1"), Lease.Ttl(300L)))
      val queued = value(runs.start(lease, request))
      val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val steps = RunSteps(
        running,
        lease,
        runs,
        journal,
        leases,
        clock,
        SharedMemory().cell(Checkpoint.Seq.first),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none)
      )
      val result = steps.code(Checkpoint.Name("code"), codec) { _ =>
        val _ =
          runs.observed(lease, running.row.id)(_.modify(_.progress).setTo(Some(RunJobs.Progress("uncommitted"))))(using
            Creator.unrecorded
          )
        throw IllegalStateException("private failure detail")
      }
      val fault = result match
        case Left(RunSteps.Halt.Fail(problems)) =>
          problems.toVector.collectFirst { case fault: RunFault => fault }.getOrElse(fail("no fault id"))
        case _ => fail("the code exception did not become a failed attempt")
      assertEquals(runs.found(running.row.id), Right(running))
      val failed = value(journal.attempts(running.row.id))
      assertEquals(failed.map(_.checkpoint.state), Vector(StepState.Failed))
      assert(failed.head.error.exists(_.shown.contains(fault.id.shown)))
      assert(failed.head.errorEntries.exists(_.shown.contains(s"\"id\": \"${fault.id.shown}\"")))
      assert(!failed.head.error.exists(_.shown.contains("private failure detail")))
    }

  test("an unstorable checkpoint rolls owner writes back and retains a failed attempt"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("failure:1"), Lease.Ttl(300L)))
      val queued = value(runs.start(lease, request))
      val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      val invalid = new RunSteps.Codec[Unit]:
        def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Unit] = Right(())
        def write(value: Unit): Checkpoint.Output = Checkpoint.Output("\"\\u0000\"")
      val steps = RunSteps(
        running,
        lease,
        runs,
        journal,
        leases,
        clock,
        SharedMemory().cell(Checkpoint.Seq.first),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none)
      )
      val result = steps.code(Checkpoint.Name("code"), invalid) { _ =>
        runs
          .observed(lease, running.row.id)(_.modify(_.progress).setTo(Some(RunJobs.Progress("uncommitted"))))(using
            Creator.unrecorded
          )
          .map(_ => ())
      }
      assert(result.isLeft)
      assertEquals(runs.found(running.row.id), Right(running))
      val failed = value(journal.attempts(running.row.id))
      assertEquals(failed.map(_.checkpoint.state), Vector(StepState.Failed))
      assertEquals(failed.flatMap(_.error), Vector(StepAttempt.Error("the run document is not valid durable JSON")))
    }

  test("an unexpected workflow exception finishes the run with a durable fault id"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("failure:1"), Lease.Ttl(300L)))
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          throw IllegalStateException("private failure detail")
      val engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        SharedMemory(),
        RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
        Live.fixed(RunSupervisorFixture.watchdog.current)
      )
      val queued = value(engine.start(lease, request))
      val failed = value(engine.execute(lease, queued.row.id))
      assertEquals(failed.state, RunState.Failed)
      val error = failed.row.observed.error.getOrElse(fail("no durable failure"))
      assert(error.shown.contains("\"id\""))
      assert(error.shown.contains("an unexpected run failure was logged as"))
      assert(!error.shown.contains("private failure detail"))
      assertEquals(runs.found(failed.row.id), Right(failed))
      assertEquals(journal.attempts(failed.row.id), Right(Vector.empty))
    }
