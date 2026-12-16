package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.{Instance, SharedMemory, TestDatabase}
import util.identity.Ids
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class MergeApplyRunsContractSuite extends FunSuite:
  private enum Twin:
    case Database, Memory
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)
  private def initial: Job.Detail = Job.Detail("{\"value\": \"initial\"}")
  private def result: Job.Detail = Job.Detail("{\"value\": \"result\"}")
  private def late: Job.Detail = Job.Detail("{\"value\": \"late\"}")
  private def pending: Job.Output = Job.Output(None, Some(Job.Digest("bundle")))

  private def fixture(twin: Twin)(work: MergeApplyRuns => Unit): Unit = twin match
    case Twin.Memory =>
      val memory = SharedMemory()
      val jobs = JobService.InMemory(memory.cell(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(79)))
      work(MergeApplyRuns.InMemory(jobs, memory.cell(())))
    case Twin.Database =>
      TestDatabase.scratch("merge-apply-runs") { settings =>
        TestDatabase.opened(settings, Instance.Holder("merge-apply-runs")) { database =>
          val _ = accepted(database.migrate())
          val jobs = JobService(database.transactor, PostgresJobRepository(), clock, Ids(clock, Random(79)))
          work(MergeApplyRuns(jobs, database.transactor))
        }
      }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: admit one apply and preserve the finished detail against late workers"):
      fixture(twin) { runs =>
        val running = accepted(runs.start(initial, pending, Creator.unrecorded))
        assert(Stage.same(one = running.stage, other = Stage.Running))
        assertEquals(running.output, pending)
        assertEquals(accepted(runs.status(running.id)).output, pending)
        assertEquals(
          runs.start(initial, pending, Creator.unrecorded).left.map(_.toVector),
          Left(Vector(MergeApplyRuns.Refused.Busy))
        )
        val output = Job.Output(Some(Job.Result("{}")), Some(Job.Digest("bundle")))
        val done = accepted(runs.finish(running.id, result, None, None, output))
        assert(Stage.same(one = done.stage, other = Stage.Done))
        assertEquals(done.detail, Some(result))
        assertEquals(done.output, output)
        assertEquals(done.progress, None)
        assert(runs.finish(running.id, late, Some(Job.Progress("late")), None, Job.Output.empty).isLeft)
        assertEquals(accepted(runs.status(running.id)).detail, Some(result))
        assertEquals(accepted(runs.status(running.id)).output, output)
        assertEquals(accepted(runs.interrupted()), Job.Count(0))
        assert(runs.start(initial, pending, Creator.unrecorded).isRight)
      }

    test(s"${twin.toString}: failed apply retains the failure and admits a new run"):
      fixture(twin) { runs =>
        val running = accepted(runs.start(initial, pending, Creator.unrecorded))
        val entries =
          NonEmptyVector.one(Job.Entry(Job.Entry.Group("Apply"), Job.Entry.Case("Refused"), Job.Entry.Text("refused")))
        val failed =
          accepted(runs.finish(running.id, result, Some(Job.Progress("failed")), Some(entries), Job.Output.empty))
        assert(Stage.same(one = failed.stage, other = Stage.Failed))
        assertEquals(failed.problems, Some(entries))
        assert(runs.start(initial, pending, Creator.unrecorded).isRight)
      }

    test(s"${twin.toString}: restart interrupts running work and refuses its late success"):
      fixture(twin) { runs =>
        val running = accepted(runs.start(initial, pending, Creator.unrecorded))
        assertEquals(accepted(runs.interrupted()), Job.Count(1))
        val interrupted = accepted(runs.status(running.id))
        assert(Stage.same(one = interrupted.stage, other = Stage.Failed))
        assertEquals(interrupted.detail, Some(initial))
        assertEquals(interrupted.problems, Some(NonEmptyVector.one(Job.Entry.interrupted)))
        assert(runs.finish(running.id, late, Some(Job.Progress("done")), None, Job.Output.empty).isLeft)
        assertEquals(accepted(runs.status(running.id)).detail, Some(initial))
        assertEquals(accepted(runs.interrupted()), Job.Count(0))
      }
  }
