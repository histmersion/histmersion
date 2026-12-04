package com.histmersion.util.jobs.stored

import com.histmersion.domain.kernel.creator.Creator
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
  private val unknown = """{"kind": "unknown"}"""

  private def rowOf(status: String, error: Option[String], creator: String): JobRow =
    full(status = status, error = error, creator = creator, params = "{}", detail = None, result = None)

  private def full(
      status: String,
      error: Option[String],
      creator: String,
      params: String,
      detail: Option[String],
      result: Option[String]
  ): JobRow =
    JobRow(
      id = id,
      kind = Job.Kind("ingest"),
      status = status,
      progress = None,
      created = at,
      updated = at,
      error = error,
      creator = creator,
      params = params,
      detail = detail,
      result = result,
      citekey = None,
      sha256 = None,
      acquireItem = None
    )

  private def row(status: String): JobRow = rowOf(status = status, error = None, creator = unknown)

  test("a row's error is absent, a list of entries, or unreadable"):
    def storing(error: Option[String]): JobRow.Error =
      rowOf(status = "failed", error = error, creator = unknown).errorReadable
    assertEquals(storing(None), JobRow.Error.Absent)
    assertEquals(
      storing(Some("""[{"group": "Run", "case": "Interrupted", "data": {}, "text": "interrupted by a restart"}]""")),
      JobRow.Error.Entries
    )
    assertEquals(storing(Some("\"connection refused\"")), JobRow.Error.Unreadable)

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

  test("a row reads with the creator its document records, and not at all with one no creator reads from"):
    val manual = rowOf(status = "queued", error = None, creator = """{"kind": "manual", "surface": "cli"}""")
    assertEquals(manual.job.map(_.creator), Some(Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))))
    val refused = rowOf(status = "queued", error = None, creator = """{"kind": "robot"}""")
    assert(refused.stage.isDefined)
    assertEquals(refused.recordedCreator, None)
    assertEquals(refused.job, None)
    assertEquals(refused.unreadable, Vector(JobRow.Column.Creator))

  test("params, detail and result read as JSON objects, detail and result absent or an object"):
    val fine = row("done")
    assertEquals(fine.unreadable, Vector.empty)
    def documents(params: String, detail: Option[String], result: Option[String]): Vector[JobRow.Column] =
      full(
        status = "done",
        error = None,
        creator = unknown,
        params = params,
        detail = detail,
        result = result
      ).unreadable
    assertEquals(documents(params = """{"about": 1}""", detail = Some("{}"), result = Some("{}")), Vector.empty)
    assertEquals(
      documents(params = "[]", detail = Some("\"done\""), result = Some("{")),
      Vector(JobRow.Column.Params, JobRow.Column.Detail, JobRow.Column.Result)
    )
    assertEquals(
      rowOf(status = "done", error = Some("[]"), creator = unknown).unreadable,
      Vector(JobRow.Column.Error)
    )
