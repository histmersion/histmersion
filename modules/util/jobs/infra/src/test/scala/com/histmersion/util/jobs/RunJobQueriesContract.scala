package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.util.Random

abstract class RunJobQueriesContract extends FunSuite:
  protected def withJobs[A](use: RunJobs => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def now: RunJobs.Stamp = RunJobs.Stamp.now(clock)

  private def row(
      ids: IdSource,
      status: RunJobs.Status,
      pipeline: RunJobs.Pipeline,
      resumeAt: Option[RunJobs.Stamp]
  ): RunJobs.Row =
    RunJobs.Row(
      ids.next[RunJobs.Row](),
      status,
      pipeline,
      RunJobs.Target("t"),
      RunJobs.Document("{}"),
      RunJobs.Dry.No,
      summon[Creator],
      created = now,
      updated = now,
      observed = RunJobs.Observed.empty.modify(_.resumeAt).setTo(resumeAt)
    )

  private val waiting = RunJobs.Status("waiting")
  private val paused = RunJobs.Status("paused")
  private val running = RunJobs.Status("running")
  private val scripted = RunJobs.Pipeline("scripted")

  test("M7: the due query keeps every waiting run and the paused ones whose time has come, oldest first, by pipeline"):
    withJobs { jobs =>
      val ids = IdSource.counting(clock.instant())
      val first = ok(jobs.insert(row(ids, waiting, scripted, None)))
      val due = ok(jobs.insert(row(ids, paused, scripted, Some(RunJobs.Stamp.after(now, Duration.ofMinutes(-1))))))
      val atNow = ok(jobs.insert(row(ids, paused, scripted, Some(now))))
      val _ = ok(jobs.insert(row(ids, paused, scripted, Some(RunJobs.Stamp.after(now, Duration.ofMinutes(1))))))
      val _ = ok(jobs.insert(row(ids, paused, scripted, None)))
      val _ = ok(jobs.insert(row(ids, running, scripted, Some(now))))
      val _ = ok(jobs.insert(row(ids, waiting, RunJobs.Pipeline("other"), None)))
      val found = ok(jobs.due(RunJobs.Due(waiting = waiting, paused = paused, at = now, pipelines = Set(scripted))))
      assertEquals(found.rows.map(_.id), Vector(first.id, due.id, atNow.id))
      assertEquals(found.unreadable, Vector.empty)
    }

  test("law: recent is the listing kept to the given statuses and the rows created since, in the listing's order"):
    withJobs { jobs =>
      val ids = IdSource.counting(clock.instant())
      val random = Random(20261226L)
      val statuses = Vector(waiting, paused, running, RunJobs.Status("succeeded"), RunJobs.Status("failed"))
      val dayStart = RunJobs.Stamp.dayStart(clock)
      val offsets = Vector(-2880L, -61L, -1L, 0L, 1L, 30L, 720L)
      (1 to 40).foreach { _ =>
        val created = RunJobs.Stamp.after(dayStart, Duration.ofMinutes(offsets(random.nextInt(offsets.length))))
        val status = statuses(random.nextInt(statuses.length))
        val _ = ok(jobs.insert(row(ids, status, scripted, None).modify(_.created).setTo(created)))
      }
      val kept = Set(waiting, running)
      val listed = ok(jobs.listed)
      val recent = ok(jobs.recent(kept, dayStart))
      assertEquals(recent, listed.filter(found => RunJobs.isRecent(found, kept, dayStart)))
      assert(recent.exists(found => Ordering[RunJobs.Stamp].lt(found.created, dayStart)), recent)
      assert(recent.exists(found => found.created == dayStart), recent)
      assert(recent.length < listed.length, (recent.length, listed.length))
      assertEquals(ok(jobs.recent(Set.empty, RunJobs.Stamp.after(dayStart, Duration.ofDays(2)))), Vector.empty)
    }

  test("M7: every lists one status, oldest first; counted counts per status and omits a status with none"):
    withJobs { jobs =>
      val ids = IdSource.counting(clock.instant())
      val a = ok(jobs.insert(row(ids, running, scripted, None)))
      val b = ok(jobs.insert(row(ids, running, RunJobs.Pipeline("other"), None)))
      val _ = ok(jobs.insert(row(ids, paused, scripted, None)))
      assertEquals(ok(jobs.every(running)).rows.map(_.id), Vector(a.id, b.id))
      assertEquals(
        ok(jobs.counted(Set(running, paused, waiting))),
        Map(running -> RunJobs.Count(2L), paused -> RunJobs.Count(1L))
      )
    }
