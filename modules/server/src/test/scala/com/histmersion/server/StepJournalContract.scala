package com.histmersion
package server

import domain.automation.agents.{
  Checkpoint,
  Lease,
  LeaseService,
  RunService,
  RunState,
  StepAttempt,
  StepJournal,
  StepState
}
import domain.automation.models.{Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.jobs.RunJobs
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class StepJournalContract extends FunSuite:
  protected def withJournal[A](use: (RunService, LeaseService, StepJournal, LeaseServiceContract.Moving) => A): A

  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(p => fail(p.toString), identity)

  private def started(runs: RunService, leases: LeaseService): (Lease, RunService.Record) =
    val lease = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.A, LeaseServiceContract.Ttl))
    val queued = value(
      runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("fixture"),
          RunJobs.Document("{}"),
          RunJobs.Dry.Yes
        )
      )
    )
    (lease, value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running)))

  private def attempt(run: RunService.Record, clock: LeaseServiceContract.Moving): StepAttempt =
    StepAttempt(
      run = run.row.id,
      checkpoint =
        Checkpoint(Checkpoint.Seq.first, Checkpoint.Name("code"), StepState.Done, Checkpoint.Output("\"ok\"")),
      attempt = StepState.Attempt(1),
      kind = StepAttempt.Kind.Code,
      model = None,
      actualModel = None,
      usage = Usage.none,
      cost = Price.Usd.none,
      error = None,
      started = RunJobs.Stamp.now(clock),
      finished = RunJobs.Stamp.now(clock),
      wouldWrite = None,
      firstCallTokens = None,
      turns = None,
      trace = Vector(
        StepAttempt.Message(
          StepAttempt.Message.Number(1),
          StepAttempt.Message.Role("user"),
          content = Some(StepAttempt.Message.Text("prompt")),
          tool = None,
          input = None,
          result = None,
          latency = None
        )
      )
    )

  test("an attempt and every trace message publish together and read back unchanged"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      assertEquals(journal.record(lease, record), Right(record))
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
      assert(journal.record(lease, record).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
    }

  test("a failed attempt may be retried, a completed checkpoint may never be replaced"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val done = attempt(run, clock)
      val failed = done
        .modify(_.checkpoint.state)
        .setTo(StepState.Failed)
        .modify(_.error)
        .setTo(Some(StepAttempt.Error("validation's words")))
      assertEquals(journal.record(lease, failed), Right(failed))
      val retried = done.modify(_.attempt).setTo(StepState.Attempt(2))
      assertEquals(journal.record(lease, retried), Right(retried))
      assert(journal.record(lease, done.modify(_.attempt).setTo(StepState.Attempt(3))).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector(failed, retried)))
    }

  test("law: two concurrent publications of an attempt leave one complete trace"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      val results = Scope.supervised {
        Vector.fill(2)(Scope.fork(journal.record(lease, record))).map(_.join())
      }
      assertEquals(results.count(_.isRight), 1)
      assertEquals(journal.attempts(run.row.id), Right(Vector(record)))
    }

  test("an expired holder's late result records neither an attempt nor a trace"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      clock.advance(31L)
      val _ = value(leases.takeOver(Lease.Name.agents, LeaseServiceContract.B, LeaseServiceContract.Ttl))
      assert(journal.record(lease, attempt(run, clock)).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector.empty))
    }

  test("pending steps and duplicate trace numbers publish nothing"):
    withJournal { (runs, leases, journal, clock) =>
      val (lease, run) = started(runs, leases)
      val record = attempt(run, clock)
      assert(journal.record(lease, record.modify(_.checkpoint.state).setTo(StepState.Pending)).isLeft)
      assert(journal.record(lease, record.modify(_.trace).using(messages => messages ++ messages)).isLeft)
      assertEquals(journal.attempts(run.row.id), Right(Vector.empty))
    }
