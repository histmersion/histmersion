package com.histmersion.server.logging

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.{Instance, Sql, TestDatabase}
import com.histmersion.util.jobs.{Job, JobService, PostgresJobRepository}
import com.histmersion.util.log.{
  Event,
  JournalFiles,
  LogService,
  PostgresEventRepository,
  Query,
  Trace,
  TracedTransactor,
  Tracing
}
import com.histmersion.util.log.stored.{EventRow, LogTables}
import com.histmersion.util.storage.{Files, Location}
import java.time.{Clock, Instant, ZoneOffset}
import java.util.SplittableRandom
import munit.FunSuite

final class LogTablesDbSuite extends FunSuite:
  private val start = Instant.parse("2026-11-20T12:00:00.123456Z")
  private val clock = Clock.fixed(start, ZoneOffset.UTC)

  private def ids(seed: Long): IdSource =
    val random = SplittableRandom(seed)
    new IdSource:
      def next[E](): Id[E] = Id.v7[E](start, Id.Random(high = random.nextLong(), low = random.nextLong()))

  test("the data check reads every row of log_events, log_writes and log_counts, naming each it cannot read"):
    TestDatabase.scratch("logtables") { settings =>
      TestDatabase.opened(settings, Instance.Holder("log-tables-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val made = ids(1L)
        val journal = JournalFiles(Files.inMemory(Location.Logs))
        val log = LogService(database.transactor, PostgresEventRepository(), journal, clock, made)
        val trace = Trace.minted(made, label = Some(Trace.Label("session-7")))
        val events = Vector(
          Event(
            id = made.next[Event](),
            at = Event.At.of(clock),
            trace = trace,
            actor = Event.Actor.Client,
            subjects = Vector(trace.subject),
            what = Event.What.ToolCalled(Event.Tool("search"))
          ),
          Event(
            id = made.next[Event](),
            at = Event.At.of(clock),
            trace = trace,
            actor = Event.Actor.Server,
            subjects = Vector(Event.ProblemId("p1").subject),
            what = Event.What.ProblemRaised(id = Some(Event.ProblemId("p1")), problem = Event.ProblemCase("x.Y"))
          )
        )
        val cleared = database.transactor.write(
          Right(sql"DELETE FROM log_writes".update.written + sql"DELETE FROM log_counts".update.written)
        )
        assert(cleared.isRight)
        assertEquals(log.store(events, Query.Limit.one), Right(Vector.empty))
        val foreign = database.transactor.write(
          Right(
            sql"""INSERT INTO log_events (id, at, trace, label, kind, problem, subjects, event)
                  VALUES ('0193a1b2-0000-7000-8000-000000000001', now(), '0193a1b2-0000-7000-8000-000000000002',
                          NULL, 'Mystery', false, '{}', '{"what":{"Mystery":{}}}'),
                         ('0193a1b2-0000-7000-8000-000000000003', now(), '0193a1b2-0000-7000-8000-000000000002',
                          NULL, 'ToolCalled', true, '{}',
                          '{"id":"0193a1b2-0000-7000-8000-000000000003","at":"2020-01-01T00:00:00Z","trace":"0193a1b2-0000-7000-8000-000000000002","label":null,"actor":"Client","subjects":[],"what":{"ToolCalled":{"tool":"x"}}}')""".update.written +
              sql"""INSERT INTO log_writes (trace, tbl, op, rows) VALUES (gen_random_uuid(), 'jobs', 'insert', 1)""".update.written +
              sql"""INSERT INTO log_counts (minute, tbl, op, n) VALUES (now(), 'agent_leases', 'update', 2),
                                                                       (now(), 'agent_leases', 'upsert', 1)""".update.written
          )
        )
        assertEquals(foreign, Right(5))
        val report = database.transactor.read(LogTables().check(Sql.FetchSize(1)))
        assertEquals(
          report,
          Right(
            LogTables.Report(
              events = LogTables.Events(
                read = 2L,
                unreadable = Map(
                  LogTables.Unread("Mystery", EventRow.Column.Document) -> 1L,
                  LogTables.Unread("ToolCalled", EventRow.Column.Identity) -> 1L,
                  LogTables.Unread("ToolCalled", EventRow.Column.Problem) -> 1L
                )
              ),
              writes = LogTables.Rows(read = 1L, unreadable = 0L),
              counts = LogTables.Rows(read = 1L, unreadable = 1L)
            )
          )
        )
      }
    }

  test("a traced write carries its trace and label to the triggers and to the job it creates"):
    TestDatabase.scratch("logtraced") { settings =>
      TestDatabase.opened(settings, Instance.Holder("log-traced-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val made = ids(2L)
        val tracing = Tracing(made)
        val traced = TracedTransactor(database.transactor, tracing)
        val jobs = JobService(traced, PostgresJobRepository(), clock, made)
        val span = tracing.opened(Some(Trace.Label("session-7")), Event.Actor.Client)
        val created = tracing.within(span)(jobs.create(Job.Kind("ingest"), Creator.unrecorded, None))
        val job = created.getOrElse(fail("no job"))
        val staged = database.transactor.read(
          sql"SELECT trace, label FROM log_writes WHERE tbl = 'jobs' ORDER BY seq"
            .query[(Id[Trace], Option[Trace.Label])]
            .rows
        )
        assertEquals(staged, Right(Vector((span.trace.id, Some(Trace.Label("session-7"))))))
        val kept = database.transactor.read(
          sql"SELECT trace_id FROM jobs WHERE id = ${job.id}::text".query[Option[Id[Trace]]].rows
        )
        assertEquals(kept, Right(Vector(Some(span.trace.id))))
        val untraced = jobs.create(Job.Kind("ingest"), Creator.unrecorded, None)
        assert(untraced.isRight)
        val traces = database.transactor.read(
          sql"SELECT DISTINCT trace FROM log_writes WHERE tbl = 'jobs' ORDER BY trace".query[Id[Trace]].rows
        )
        assertEquals(traces.map(_.size), Right(2), "an untraced transaction gets a trace of its own")
      }
    }
