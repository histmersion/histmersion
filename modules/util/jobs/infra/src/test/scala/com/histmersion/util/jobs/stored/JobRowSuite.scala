package com.histmersion.util.jobs.stored

import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.Job
import com.histmersion.util.jobs.verified.Stage
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import munit.FunSuite

final class JobRowSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC)
  private val at = Job.Time.of(clock)
  private val id = Ids(clock, Random(3)).next[Job]()

  private def row(status: String): JobRow =
    JobRow(id = id, kind = Job.Kind("ingest"), status = status, progress = None, created = at, updated = at)

  test("the stored stages are the current app's status words"):
    assertEquals(
      StoredStage.values.toVector.map(_.wire),
      Vector("queued", "running", "paused", "done", "failed", "cancelled")
    )

  test("every stored stage reads back as its stage"):
    StoredStage.values.foreach { stored =>
      assertEquals(row(stored.wire).job.map(job => Stage.same(one = job.stage, other = stored.stage)), Some(true))
    }

  test("a status no stage stores does not read, and is not defaulted"):
    assertEquals(row("interrupted").job, None)
    assertEquals(row("Queued").job, None)
