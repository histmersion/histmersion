package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.sql
import com.histmersion.util.database.{Database, Instance, Sql, TestDatabase}
import com.histmersion.util.database.Sql.written
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.{Job, JobService, PostgresJobRepository}
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import munit.FunSuite

final class JobTableSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC)

  test("every row of jobs is read in pages; runs are counted apart, a row no stage reads by kind and status"):
    TestDatabase.scratch("jobtable") { settings =>
      Database.open(settings, Instance.Holder("job-table-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val jobs = JobService(
          transactor = database.transactor,
          repository = PostgresJobRepository(),
          clock = clock,
          ids = Ids(clock, Random(5))
        )
        Vector.fill(7)(jobs.create(Job.Kind("ingest"))).foreach(created => assert(created.isRight))
        val stranger = database.transactor.write(
          Right(
            sql"""INSERT INTO jobs (id, kind, status, creator)
                  VALUES ('0193a1b2-0000-7000-8000-000000000001', 'agent', 'waiting', '{"kind": "unknown"}'),
                         ('0193a1b2-0000-7000-8000-000000000002', 'agent', 'done', '{"kind": "unknown"}'),
                         ('0193a1b2-0000-7000-8000-000000000003', 'ingest', 'waiting', '{"kind": "unknown"}')""".update.written
          )
        )
        assertEquals(stranger, Right(3))
        val report = database.transactor.read(JobTable().check(Sql.FetchSize(3)))
        assertEquals(
          report,
          Right(
            JobTable.Report(
              read = 7L,
              runs = 2L,
              refused = Map(JobTable.Refusal(kind = Job.Kind("ingest"), status = "waiting") -> 1L)
            )
          )
        )
      }
    }

  test("an agent run is counted as a run in any status, never read as a job or refused"):
    val at = Job.Time.of(clock)
    val ids = Ids(clock, Random(7))
    val ocr = Job.Kind("ocr")
    def row(kind: Job.Kind, status: String): JobRow =
      JobRow(id = ids.next[Job](), kind = kind, status = status, progress = None, created = at, updated = at)
    val rows = Vector(
      row(kind = JobTable.runs, status = "waiting"),
      row(kind = Job.Kind("agent"), status = "running"),
      row(kind = ocr, status = "done"),
      row(kind = ocr, status = "waiting")
    )
    assertEquals(
      JobTable.counted(rows.iterator),
      JobTable.Report(read = 1L, runs = 2L, refused = Map(JobTable.Refusal(Job.Kind("ocr"), "waiting") -> 1L))
    )

  test("an empty table reads as nothing read and nothing refused"):
    assertEquals(JobTable.counted(Iterator.empty), JobTable.Report(read = 0L, runs = 0L, refused = Map.empty))
