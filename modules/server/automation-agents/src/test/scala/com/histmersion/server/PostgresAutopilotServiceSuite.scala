package com.histmersion
package server

import domain.automation.autopilot.{AutoDecisions, AutopilotService, PostgresAutopilotRepository}
import domain.automation.managers.Manager
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

import java.time.Clock

import scala.concurrent.duration.Duration

final class PostgresAutopilotServiceSuite extends AutopilotServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withAutopilot[A](clock: Clock)(use: AutopilotService => A): A =
    opened(database => use(AutopilotService(database.transactor, PostgresAutopilotRepository(), clock)))

  private def opened[A](use: Database => A): A =
    TestDatabase.scratch("m9_autopilot") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-autopilot")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(database)
      }
    }

  test("continuation: master's stored switch, paused list, drain and cadences read as stored and stay apart"):
    opened { database =>
      val _ = database.transactor.write {
        val _ = sql"""UPDATE agent_autopilot SET enabled = true, changed_at = '2026-12-01T10:00:00Z',
            changed_by = 'owner', paused = '{seed:veii,watch:veii}', last_ensure_at = '2026-12-19T08:00:00Z',
            last_backup_at = '2026-12-18T03:00:00Z', last_lint_at = '2026-12-17T03:00:00Z', max_active_goals = 3,
            scheduler_strategy = 'goal-first', scheduler_by = 'owner', scheduler_at = '2026-12-02T00:00:00Z',
            last_digest_at = '2026-12-19T18:00:00Z', drain_since = '2026-12-20T07:00:00Z', drain_by = 'owner',
            drained_at = NULL
          WHERE id""".update.written
        Right(())
      }
      val autopilot = AutopilotService(database.transactor, PostgresAutopilotRepository(), TestComposition.clock)
      val record = autopilot.current.fold(problems => fail(problems.toString), identity)
      assertEquals(record.mode, AutopilotService.Mode.Finish)
      assertEquals(record.drainage, AutoDecisions.Drainage.Draining)
      assertEquals(record.paused, Vector(Manager.Id("seed:veii"), Manager.Id("watch:veii")))
      assert(record.cadences.ensure.nonEmpty && record.cadences.backup.nonEmpty, record)
      assert(record.cadences.lint.nonEmpty && record.cadences.digest.nonEmpty, record)
      val _ = autopilot
        .stamped(AutopilotService.Cadence.Lint)
        .fold(problems => fail(problems.toString), identity)
      val kept = database.transactor
        .read(
          sql"""SELECT max_active_goals, scheduler_strategy FROM agent_autopilot WHERE id ORDER BY id"""
            .query[(Option[Int], Option[String])]
            .rows
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(kept, Vector((Some(3), Some("goal-first"))))
    }
