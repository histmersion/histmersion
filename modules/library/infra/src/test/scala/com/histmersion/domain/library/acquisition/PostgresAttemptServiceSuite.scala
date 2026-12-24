package com.histmersion.domain.library.acquisition

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.written
import java.time.{Clock, Instant, ZoneOffset}

final class PostgresAttemptServiceSuite extends AttemptServiceContract:
  protected def withServices[A](clock: Clock)(
      use: (WorklistService, AttemptService) => Granted.LibraryWrite ?=> A
  ): A =
    TestDatabase.scratch("a4_attempts") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-attempt-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), clock)
        use(worklist, AttemptService(database.transactor, PostgresAttemptRepository(), worklist))(using
          Granted.LibraryWrite(Principal.Local)
        )
      }
    }

  private def added(text: Worklist.Text): Worklist.Added =
    Worklist.Added(text, None, Worklist.Status.Open, None, None, None, None, Creator.Manual(Creator.Part.Unrecorded))

  test("one unreadable stored attempt reads as unreadable with its words, and the other items keep their history"):
    val clock = Clock.fixed(Instant.parse("2026-12-06T10:15:30Z"), ZoneOffset.UTC)
    TestDatabase.scratch("a4_attempts_unreadable") { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-attempt-unreadable")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), clock)
        val service = AttemptService(database.transactor, PostgresAttemptRepository(), worklist)
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val broken = worklist.add(added(Worklist.Text("Get 10.5555/zq-broken"))).getOrElse(fail("add"))
        val kept = worklist.add(added(Worklist.Text("Get 10.5555/zq-kept"))).getOrElse(fail("add"))
        val readable = Attempt(
          Worklist.Time.of(clock),
          Attempt.Trigger.Recheck,
          Attempt.Generation("fixture-v1"),
          Attempt.Outcome.NoCopy,
          Vector.empty,
          None
        )
        assertEquals(service.record(kept.id, readable, Attempt.Kept(20)), Right(()))
        val id = broken.id
        val seeded = database.transactor.write(
          Right(
            sql"""INSERT INTO acquire_attempts (item_id, at, trigger, generation, outcome, answers)
                  VALUES ($id, now(), 'recheck', 'fixture-v1', 'no-copy',
                          '[{"fetcher":"zq-gone","said":"zq-said","why":{"group":"g","case":"c","text":"t","data":null}}]'::jsonb)""".update.written
          )
        )
        assertEquals(seeded, Right(1))
        val histories: Map[Worklist.Id, Vector[Attempt]] =
          service.of(Vector(broken.id, kept.id)).fold(problems => fail(problems.toString), identity)
        assertEquals(histories.get(kept.id), Some(Vector(readable)))
        histories.get(broken.id).flatMap(_.headOption).map(_.outcome) match
          case Some(Attempt.Outcome.Unreadable(trigger, outcome, _)) =>
            assertEquals(trigger, Attempt.Word("recheck"))
            assertEquals(outcome, Attempt.Word("no-copy"))
          case other => fail(s"not read as unreadable: ${other.toString}")
        assertEquals(histories.get(broken.id).map(Attempt.Tries.of), Some(Attempt.Tries(1)))
      }
    }
