package com.histmersion.util.jobs

import com.histmersion.util.jobs.verified.Stage
import munit.FunSuite

final class JobCountsSuite extends FunSuite:
  test("no tallies count nothing"):
    assertEquals(Job.Counts.of(Vector.empty), Job.Counts.none)

  test("tallies of one stage add up, and every stage has its own count"):
    val tallies = Vector[(Stage, Job.Count)](
      Stage.Done -> Job.Count(4),
      Stage.Queued -> Job.Count(1),
      Stage.Done -> Job.Count(6),
      Stage.Failed -> Job.Count(2),
      Stage.Cancelled -> Job.Count(3),
      Stage.Running -> Job.Count(5),
      Stage.Paused -> Job.Count(7)
    )
    assertEquals(
      Job.Counts.of(tallies),
      Job.Counts(
        queued = Job.Count(1),
        running = Job.Count(5),
        paused = Job.Count(7),
        done = Job.Count(10),
        failed = Job.Count(2),
        cancelled = Job.Count(3)
      )
    )
