package com.histmersion
package server

import domain.automation.agents.RunService
import domain.kernel.creator.Creator
import util.identity.Ids
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.Clock
import java.util.Random

abstract class RunPredecessorContract extends FunSuite:
  protected def withPrevious[A](use: (RunJobs, RunService, Clock) => A): A

  private given Creator = Creator.unrecorded

  test("an unreadable applied predecessor refuses automatic admission instead of disappearing"):
    withPrevious { (jobs, runs, clock) =>
      val at = RunJobs.Stamp.now(clock)
      val row = RunJobs.Row(
        Ids(clock, Random(63)).next[RunJobs.Row](),
        RunJobs.Status("retained-unknown-state"),
        RunJobs.Pipeline("enrich-source"),
        RunJobs.Target("zqsource2000_evidence"),
        RunJobs.Document("{}"),
        RunJobs.Dry.No,
        summon[Creator],
        created = at,
        updated = at
      )
      assert(jobs.insert(row).isRight)
      assertEquals(
        runs.previous(row.pipeline, row.target),
        Left(NonEmptyVector.one(RunService.Refused.Unreadable(row.id, row.status)))
      )
    }
