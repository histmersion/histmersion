package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.{sql, Frag}
import munit.FunSuite

import java.sql.SQLException

import scala.annotation.tailrec

final class ManagerVocabularyMigrationSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("manager-vocabulary-migration-suite")

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val states: Vector[String] = Vector("active", "paused", "stopped")
  private val statuses: Vector[String] = Vector("pending", "held", "active", "done", "stopped", "failed", "cancelled")
  private val origins: Vector[String] = Vector("selection", "person", "chain", "hint", "ingest", "cron")
  private val kinds: Vector[String] = Vector(
    "started",
    "settled",
    "evaluated",
    "stopped",
    "escalated",
    "held",
    "hint",
    "paused",
    "stall",
    "starved",
    "swept",
    "ingested",
    "cron",
    "migrated",
    "approval",
    "autopilot"
  )

  private val all: Vector[String] = Vector(
    "agent_managers_state_check",
    "manager_events_kind_check",
    "manager_items_origin_check",
    "manager_items_status_check"
  )

  private val creator = """{"kind": "unknown"}"""

  private def manager(id: String, state: String): Frag =
    sql"""INSERT INTO agent_managers (id, kind, state, creator)
          VALUES ($id, 'review', $state, $creator::jsonb)"""

  private def item(target: String, status: String, origin: String): Frag =
    sql"""INSERT INTO manager_items (manager_id, kind, target, status, origin)
          VALUES ('zz-review', 'article-review', $target, $status, $origin)"""

  private def event(kind: String): Frag =
    sql"""INSERT INTO manager_events (manager_id, kind, text) VALUES ('zz-review', $kind, 'a synthetic line')"""

  private def wrote(database: Database, statements: Vector[Frag]): Unit =
    val _ = ok(database.transactor.write(Right(statements.map(_.update.written))))

  @tailrec private def messages(thrown: Throwable, seen: Vector[String] = Vector.empty): String =
    val found = seen :+ String.valueOf(thrown.getMessage)
    Option(thrown.getCause) match
      case Some(cause) => messages(cause, found)
      case None        => found.mkString(" | ")

  private def refused(database: Database, statement: Frag, constraint: String): Unit =
    val thrown = intercept[Exception](database.transactor.write(Right(statement.update.written)))
    assert(messages(thrown).contains(constraint), messages(thrown))

  private def constraints(database: Database): Vector[String] =
    ok(
      database.transactor.read(
        sql"""SELECT conname FROM pg_constraint
               WHERE conname IN ('agent_managers_state_check', 'manager_items_status_check',
                                 'manager_items_origin_check', 'manager_events_kind_check')
               ORDER BY conname""".query[String].rows
      )
    )

  private def unconstrained(database: Database): Unit =
    wrote(
      database,
      Vector(
        sql"ALTER TABLE agent_managers DROP CONSTRAINT agent_managers_state_check",
        sql"ALTER TABLE manager_items DROP CONSTRAINT manager_items_status_check",
        sql"ALTER TABLE manager_items DROP CONSTRAINT manager_items_origin_check",
        sql"ALTER TABLE manager_events DROP CONSTRAINT manager_events_kind_check"
      )
    )

  private def guard: String = "manager_vocabulary_guard"

  private def migration: String =
    val stream = getClass.getResourceAsStream("/db/migration/V119__automation_manager_vocabularies.sql")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  private def reapplied(): Unit = TestDatabase.scripted(suite = guard, script = migration)

  test("V119 accepts every word of the four manager vocabularies and refuses any other"):
    TestDatabase.scratch("manager_vocabulary_words") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = ok(database.migrate())
        wrote(
          database,
          manager(id = "zz-review", state = "active") +: states.map(word => manager(id = s"zz-$word", state = word))
        )
        wrote(database, statuses.map(word => item(target = s"zz-$word", status = word, origin = "person")))
        wrote(database, origins.map(word => item(target = s"zz-from-$word", status = "pending", origin = word)))
        wrote(database, kinds.map(event))
        refused(database, manager(id = "zz-sleeping", state = "sleeping"), "agent_managers_state_check")
        refused(
          database,
          item(target = "zz-waiting", status = "waiting", origin = "person"),
          "manager_items_status_check"
        )
        refused(database, item(target = "zz-robot", status = "pending", origin = "robot"), "manager_items_origin_check")
        refused(database, event("Started"), "manager_events_kind_check")
      }
    }

  test("V119 refuses to start over a stored word it does not know, names it, and changes nothing"):
    TestDatabase.scratch(guard) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = ok(database.migrate())
        unconstrained(database)
        wrote(
          database,
          Vector(
            manager(id = "zz-review", state = "active"),
            item(target = "zz-a", status = "waiting", origin = "person"),
            event("tick")
          )
        )
        val thrown = intercept[SQLException](reapplied())
        assert(messages(thrown).contains("manager_events.kind 'tick'"), messages(thrown))
        assert(messages(thrown).contains("manager_items.status 'waiting'"), messages(thrown))
        assertEquals(constraints(database), Vector.empty[String], "the refused migration added no constraint")
        wrote(
          database,
          Vector(
            sql"UPDATE manager_items SET status = 'pending' WHERE target = 'zz-a'",
            sql"UPDATE manager_events SET kind = 'started' WHERE kind = 'tick'"
          )
        )
        reapplied()
        assertEquals(constraints(database), all)
        reapplied()
        assertEquals(constraints(database), all, "a second application leaves the same four constraints")
      }
    }
