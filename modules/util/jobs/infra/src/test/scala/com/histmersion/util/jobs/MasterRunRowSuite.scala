package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.{sql, Frag}
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class MasterRunRowSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("master-run-row-suite")

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val managed = Id.of[RunJobs.Row](UUID.fromString("01a2676c-3cb0-7164-9e38-58dcdd3e2ff2"))
  private val personal = Id.of[RunJobs.Row](UUID.fromString("01a2676c-3cb0-7164-9e38-58dcdd3e2ff3"))

  private def masterRows: Vector[Frag] = Vector(
    sql"""INSERT INTO jobs (id, kind, citekey, status, progress, error, sha256, created_at, updated_at, acquire_item,
                           detail, pipeline, pipeline_version, target_kind, target_id, model, budget_usd, budget_tokens,
                           warnings, params, goal_slug, parent_job, origin, result, resume_at, dry_run, manager_id,
                           manager_item, heartbeat_at, creator)
          VALUES ('01a2676c-3cb0-7164-9e38-58dcdd3e2ff2', 'agent', 'zzsmith2020', 'paused', 'classify done', NULL, NULL,
                  '2026-10-01 12:00:00+02', '2026-10-01 12:05:00+02', NULL, NULL, 'enrich-source', 2, 'source',
                  'zzsmith2020', NULL, 0.5, 400000, '{}', '{}', NULL, NULL, 'manager', NULL,
                  '2026-10-01 12:10:00+02', false, 'enrich', 7, NULL, '{"kind": "unknown"}')""",
    sql"""INSERT INTO jobs (id, kind, citekey, status, progress, error, sha256, created_at, updated_at, acquire_item,
                           detail, pipeline, pipeline_version, target_kind, target_id, model, budget_usd, budget_tokens,
                           warnings, params, goal_slug, parent_job, origin, result, resume_at, dry_run, manager_id,
                           manager_item, heartbeat_at, creator)
          VALUES ('01a2676c-3cb0-7164-9e38-58dcdd3e2ff3', 'agent', NULL, 'waiting', NULL, NULL, NULL,
                  '2026-10-02 12:00:00+02', '2026-10-02 12:05:00+02', NULL, NULL, 'review-article', 6, 'article',
                  'zz-article', NULL, NULL, NULL, '{}', '{}', NULL, NULL, 'manual', NULL, NULL, false, NULL, NULL,
                  NULL, '{"kind": "unknown"}')"""
  )

  private def withMaster[A](use: RunJobs => A): A =
    TestDatabase.scratch("master_run_rows") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = ok(database.transactor.write(Right(masterRows.map(_.update.written))))
        use(RunJobs(database.transactor, PostgresRunJobRepository()))
      }
    }

  test("H2: a run master left paused reads back with no starter, its manager and its unknown creator, and is due"):
    withMaster { jobs =>
      val row = ok(jobs.found(managed))
      assertEquals(row.starter, None)
      assertEquals(row.status, RunJobs.Status("paused"))
      assertEquals(row.pipeline, RunJobs.Pipeline("enrich-source"))
      assertEquals(row.specification.manager, Some(RunJobs.Manager("enrich")))
      assertEquals(row.specification.version, Some(RunJobs.Version(2)))
      assertEquals(row.creator, Creator.Unknown(None))
      val due = ok(
        jobs.due(
          RunJobs.Due(
            waiting = RunJobs.Status("waiting"),
            paused = RunJobs.Status("paused"),
            at = RunJobs.Stamp.now(Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)),
            pipelines = Set(RunJobs.Pipeline("enrich-source"), RunJobs.Pipeline("review-article"))
          )
        )
      )
      assertEquals(due.rows.map(_.id), Vector(managed, personal))
      assertEquals(due.unreadable, Vector.empty)
    }

  test("H2: a person's run master left waiting reads back with no starter and no manager"):
    withMaster { jobs =>
      val row = ok(jobs.found(personal))
      assertEquals(row.starter, None)
      assertEquals(row.specification.manager, None)
      assertEquals(row.specification.origin, Some(RunJobs.Origin("manual")))
    }
