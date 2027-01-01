package com.histmersion
package server

import domain.automation.managers.{Manager, ManagerService, PostgresManagerRepository}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.jobs.RunJobs

import com.augustnagro.magnum.sql

import java.time.Clock
import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.Duration

final class PostgresManagerSuite extends ManagerServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  private def opened[A](use: Database => A): A =
    TestDatabase.scratch("m9_managers") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-managers")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(database)
      }
    }

  private def started(database: Database, runs: AtomicLong)(): Id[RunJobs.Row] =
    val run = Id.v7[RunJobs.Row](TestDefaults.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
    val _ = database.transactor
      .write {
        Right(sql"""INSERT INTO jobs (id, kind, status, creator)
          VALUES ($run, 'agent', 'queued', ${StoredCreator.written(Creator.unrecorded)}::jsonb)""".update.written)
      }
      .getOrElse(fail("the run row"))
    run

  protected def withService[A](use: (ManagerService, () => Id[RunJobs.Row]) => A): A =
    opened(database =>
      use(
        ManagerService(
          database.transactor,
          PostgresManagerRepository(),
          KnownGoals.stored(database.transactor),
          TestDefaults.clock
        ),
        started(database, AtomicLong(0))
      )
    )

  protected def withGoals[A](goals: Vector[Goal.Slug], clock: Clock)(
      use: (ManagerService, () => Id[RunJobs.Row]) => A
  ): A =
    opened { database =>
      val _ = database.transactor
        .write {
          Right(goals.map { goal =>
            sql"""INSERT INTO goals (slug, title, creator)
              VALUES ($goal, 'Known goal', ${StoredCreator.written(Creator.unrecorded)}::jsonb)""".update.written
          })
        }
        .fold(_ => fail("the goal rows"), _ => ())
      use(
        ManagerService(database.transactor, PostgresManagerRepository(), KnownGoals.stored(database.transactor), clock),
        started(database, AtomicLong(0))
      )
    }

  test("master's stored managers, items, hints and events read as they are"):
    opened { database =>
      val managers = ManagerService(
        database.transactor,
        PostgresManagerRepository(),
        KnownGoals.stored(database.transactor),
        TestDefaults.clock
      )
      val _ = database.transactor.write {
        val _ = sql"SET LOCAL session_replication_role = replica".update.written
        val _ = sql"""INSERT INTO jobs (id, kind, status, creator) VALUES
          ('0190f0a0-0000-7000-8000-000000000001', 'agent', 'running', '{"kind": "unknown"}'::jsonb)""".update.written
        val _ = sql"""INSERT INTO agent_managers (id, kind, goal_slug, state, pause_runs, config, cursor, status_note,
          cron, next_tick_at, creator) VALUES ('watch:rome', 'watch', 'rome', 'paused', true,
          '{"sweeps": ["acquisition"], "autoIngest": true, "dailyUsd": 0.5, "models": [{"role": "planner", "model": "a/b"}]}'::jsonb,
          '{}'::jsonb, 'swept 3', '@weekly', '2026-12-01T00:00:00Z',
          '{"kind": "automated", "plugin": "engine", "workflow": "managers", "agent": {"kind": "code"}, "surface": "internal"}'::jsonb)""".update.written
        val _ = sql"""INSERT INTO manager_items (id, manager_id, kind, target, status, priority, attempts, failures,
          run_id, evaluated_run, not_before, hold, state, outcome, origin) VALUES
          (41, 'watch:rome', 'oa-ingest', '10.1/x', 'held', 3, 2, 1, NULL, '0190f0a0-0000-7000-8000-000000000001',
            '2026-12-02T00:00:00Z', '{"until": "2026-12-09", "reason": "", "focus": "rome"}'::jsonb,
            '{"oa": {"doi": "10.1/x", "goals": ["rome"]}, "history": null}'::jsonb, NULL, 'cron'),
          (42, 'watch:rome', 'acquisition-sweep', 'rome', 'active', 0, 1, 0,
            '0190f0a0-0000-7000-8000-000000000001', NULL, NULL, NULL, '{}'::jsonb, NULL, 'selection')""".update.written
        val _ = sql"""INSERT INTO manager_hints (id, manager_id, item_id, text, effect, author, standing, creator) VALUES
          (7, 'watch:rome', NULL, 'look at Ostia', '{"action": "prioritise", "targets": ["ostia"], "config": null}'::jsonb,
           'owner', false, '{"kind": "unattributed", "surface": "cli"}'::jsonb)""".update.written
        val _ = sql"""INSERT INTO manager_events (id, manager_id, item_id, run_id, at, kind, text) VALUES
          (90, 'watch:rome', 42, '0190f0a0-0000-7000-8000-000000000001', '2026-12-01T00:00:00Z', 'cron', 'fired')""".update.written
        val _ = sql"SELECT setval('manager_events_id_seq', 90)".query[Long].rows
        Right(())
      }
      val watcher = managers.found(Manager.Id("watch:rome")).getOrElse(fail("manager"))
      assertEquals((watcher.state, watcher.pauseRuns), (Manager.State.Paused, Manager.PauseRuns(literal = true)))
      assertEquals(watcher.config.sweeps, Some(Vector(Manager.Config.Sweep("acquisition"))))
      val items = managers.items(Manager.Id("watch:rome"), Set.empty).fold(_ => fail("items"), identity)
      assertEquals(items.map(_.status), Vector(Manager.Item.Status.Held, Manager.Item.Status.Active))
      assertEquals(items.head.hold.flatMap(_.focus), Some(Manager.Item.Hold.Focus("rome")))
      assertEquals(items.head.state, Manager.Item.State("""{"oa":{"doi":"10.1/x","goals":["rome"]}}"""))
      val hints = managers.live(Manager.Id("watch:rome"), None).fold(_ => fail("hints"), identity)
      assertEquals(
        hints.map(hint => (hint.standing, hint.effect.map(_.action))),
        Vector(
          (Manager.Hint.Standing.Once, Some(Manager.Hint.Effect.Action("prioritise")))
        )
      )
      val events =
        managers.events(Manager.Id("watch:rome"), None, Manager.Event.Limit(5)).fold(_ => fail("events"), identity)
      assertEquals(events.map(_.kind), Vector(Manager.Event.Kind.Fired))
      val next = managers
        .appended(
          Manager.Event.Written(Manager.Id("watch:rome"), None, None, Manager.Event.Kind.Swept, Manager.Event.Text("x"))
        )
        .getOrElse(fail("append"))
      assert(summon[Ordering[Manager.Event.Id]].gt(next.id, events.head.id))
    }

  test("a manager's cursor is kept as stored through every write"):
    opened { database =>
      val managers = ManagerService(
        database.transactor,
        PostgresManagerRepository(),
        KnownGoals.stored(database.transactor),
        TestDefaults.clock
      )
      given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))
      val _ = managers
        .create(
          ManagerServiceContract
            .created(Manager.Id("review"), ManagerKindDefinition.Kind("review"), Manager.State.Paused)
        )
        .getOrElse(fail("create"))
      val cursor = """{"kept": [1, "é"]}"""
      val _ = database.transactor.write {
        Right(sql"UPDATE agent_managers SET cursor = $cursor::jsonb WHERE id = 'review'".update.written)
      }
      val _ = managers.noted(Manager.Id("review"), Manager.StatusLine("x")).getOrElse(fail("note"))
      val _ = managers.scheduled(Manager.Id("review"), None).getOrElse(fail("schedule"))
      assertEquals(
        database.transactor.read(sql"SELECT cursor::text FROM agent_managers WHERE id = 'review'".query[String].rows),
        Right(Vector("""{"kept": [1, "é"]}"""))
      )
    }
