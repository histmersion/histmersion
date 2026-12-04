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

  test("every row of jobs is read in pages, and a row no stage reads is counted by kind and status"):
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
                  VALUES ('0193a1b2-0000-7000-8000-000000000001', 'agent', 'waiting', '{"kind": "unknown"}')""".update.written
          )
        )
        assertEquals(stranger, Right(1))
        val report = database.transactor.read(JobTable().check(Sql.FetchSize(3)))
        assertEquals(
          report,
          JobTable.Report(
            read = 7L,
            refused = Map(JobTable.Refusal(kind = Job.Kind("agent"), status = "waiting") -> 1L)
          )
        )
      }
    }

  test("an empty table reads as nothing read and nothing refused"):
    assertEquals(JobTable.counted(Iterator.empty), JobTable.Report(read = 0L, refused = Map.empty))
