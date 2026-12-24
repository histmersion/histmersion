package com.histmersion
package util.database

import domain.kernel.problem.Problems
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PlanDroppedMigrationSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("plan-dropped-migration-suite")

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def article: String =
    """{"slug": "zz-article", "title": "A synthetic article", "kind": "overview", "filter": {"query": null,
      |"topics": ["volcanism"], "tags": [], "status": [], "places": [], "authors": [], "from": null, "to": null,
      |"extraQueries": []}, "why": "nothing covers it", "hits": 12, "overlap": 0.25, "overlapWith": null}""".stripMargin

  private def answered: String =
    """{"group": "Content", "case": "Answer", "text": "zz-article was proposed twice", "data": null}"""

  private def masterPlan: String =
    s"""{"goal": "zz-goal", "rationale": "two articles cover the goal", "articles": [$article],
       |"dropped": ["zz-other: a near duplicate of zz-article", $answered,
       |"zz-third: no sources match its filter"]}""".stripMargin

  private def nextPlan: String =
    s"""{"goal": "zz-goal", "rationale": "two articles cover the goal", "articles": [$article],
       |"dropped": [{"group": "Content", "case": "Text", "text": "zz-other: a near duplicate of zz-article",
       |"data": null}, $answered, {"group": "Content", "case": "Text",
       |"text": "zz-third: no sources match its filter", "data": null}]}""".stripMargin

  private def goalPlan: String = """{"goal": "zz-goal", "dropped": ["kept as master wrote it"]}"""

  private def equal(database: Database, id: Long, expected: String): Boolean =
    ok(
      database.transactor.read(
        sql"SELECT proposal = $expected::jsonb FROM approvals WHERE id = $id".query[Boolean].rows
      )
    ).headOption.getOrElse(fail(s"approval $id is gone"))

  private def suite: String = "plan_dropped_migration"

  private def migration: String =
    val stream = getClass.getResourceAsStream("/db/migration/V118__automation_plan_dropped_issues.sql")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  private def reapplied(): Unit = TestDatabase.scripted(suite = suite, script = migration)

  private def seeded(database: Database): Unit =
    val _ = ok(
      database.transactor.write(
        Right(
          Vector(
            sql"""INSERT INTO approvals (id, job_id, kind, proposal, state, result, created_at, decided_at, subject,
                                       creator)
                  VALUES (291, NULL, 'article-plan', $masterPlan::jsonb, 'approved', 'approved',
                          '2026-10-21 10:00:00+02', '2026-10-21 11:00:00+02', 'zz-goal', '{"kind": "unknown"}')""".update.written,
            sql"""INSERT INTO approvals (id, job_id, kind, proposal, state, result, created_at, decided_at, subject,
                                       creator)
                  VALUES (292, NULL, 'goal-plan', $goalPlan::jsonb, 'approved', 'approved',
                          '2026-10-21 10:00:00+02', '2026-10-21 11:00:00+02', 'zz-goal', '{"kind": "unknown"}')""".update.written
          )
        )
      )
    )

  test("N1: V118 rewrites master's plain-string dropped entries of article plans, in place and in order, once"):
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = ok(database.migrate())
        seeded(database)
        assert(equal(database, 291, masterPlan))
        reapplied()
        assert(equal(database, 291, nextPlan), "the article plan's strings became Content/Text issues")
        assert(equal(database, 292, goalPlan), "another kind's proposal is untouched")
        reapplied()
        assert(equal(database, 291, nextPlan), "a second application changes nothing")
      }
    }
