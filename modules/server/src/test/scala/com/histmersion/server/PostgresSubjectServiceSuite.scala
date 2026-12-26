package com.histmersion
package server

import domain.automation.subjects.{AgentRun, Autopilot, Goal, PostgresSubjectRepository, SubjectService, SubjectState}
import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, DatabaseProblem, Instance, Schema, TestDatabase}
import util.database.Sql.written
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, SqlException}

final class PostgresSubjectServiceSuite extends SubjectServiceContract:
  import SubjectServiceContract.*

  private def unknown: String = """{"kind": "unknown"}"""

  private def seeded(state: SubjectState)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"SET LOCAL session_replication_role = replica".update.written
    state.runs.foreach { run =>
      val _ = sql"""INSERT INTO jobs (id, kind, status, created_at, creator)
                    VALUES (${run.id}, ${AgentRun.Kind.agent}, 'done', ${run.started}, $unknown::jsonb)""".update.written
    }
    state.steps.zipWithIndex.foreach { (step, index) =>
      val _ = sql"""INSERT INTO agent_steps (job_id, seq, attempt, name, kind, status)
                    VALUES (${step.run}, ${index + 1}, 1, ${step.name}, 'code', 'done')""".update.written
    }
    state.items.foreach { item =>
      val _ =
        sql"""INSERT INTO manager_items (id, manager_id, kind, target, status, outcome, attempts, run_id, origin,
                                         updated_at)
              VALUES (${item.id}, ${item.manager}, ${item.kind}, ${item.target}, ${item.status.wire}, ${item.outcome},
                      ${item.attempts}, ${item.run}, 'person', ${item.updated})""".update.written
    }
    state.goals.foreach { goal =>
      val _ = sql"""INSERT INTO goals (slug, title, status, creator)
                    VALUES (${goal.slug}, ${goal.title}, ${goal.status.wire}, $unknown::jsonb)""".update.written
    }
    state.links.foreach { link =>
      val _ = sql"""INSERT INTO goal_links (goal_slug, kind, ref, creator)
                    VALUES (${link.goal}, ${link.kind.wire}, ${link.ref}, $unknown::jsonb)""".update.written
    }
    state.approvals.foreach { approval =>
      val _ = sql"""INSERT INTO approvals (id, kind, proposal, state, subject, creator)
                    VALUES (${approval.id}, ${approval.kind}, '{}'::jsonb, ${approval.state}, ${approval.subject},
                            $unknown::jsonb)""".update.written
    }
    val draining = if state.autopilot.draining == Autopilot.Draining(literal = true) then
      Some(Autopilot.Time.lift.carried(at("2026-12-13T10:00:00Z")))
    else None
    val _ = sql"UPDATE agent_autopilot SET enabled = ${state.autopilot.enabled}, drain_since = $draining".update.written
    state.ingested.zipWithIndex.foreach { (time, index) =>
      val _ = sql"""INSERT INTO manager_events (id, manager_id, at, kind, text)
        VALUES (${index + 1}, 'synthetic', $time, 'ingested', 'synthetic ingest')""".update.written
    }
    Right(())

  private def opened[A](suite: String, state: SubjectState)(use: Database => A): A =
    TestDatabase.scratch(suite, collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("subject-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write(seeded(state)).getOrElse(fail("fixture insert"))
        use(database)
      }
    }

  protected def withService[A](state: SubjectState)(use: SubjectService => A): A =
    opened("automation_subjects", state)(database =>
      use(SubjectService(database.transactor, PostgresSubjectRepository()))
    )

  test("a job of another kind is no run; a status outside the vocabulary refuses the read"):
    opened("automation_subjects_refused", world) { database =>
      val service = SubjectService(database.transactor, PostgresSubjectRepository())
      val refused = intercept[SqlException](
        database.transactor.write(
          Right(sql"""UPDATE manager_items SET status = 'resting' WHERE id = 5""".update.written)
        )
      )
      assert(refused.getMessage.contains("manager_items_status_check"), refused.getMessage)
      val unconstrained = database.transactor.write(
        Right(sql"""ALTER TABLE manager_items DROP CONSTRAINT manager_items_status_check""".update.written)
      )
      assertEquals(unconstrained, Right(0))
      val written = database.transactor.write(
        Right(
          (
            sql"""INSERT INTO jobs (id, kind, status, creator) VALUES ('zz-ocr', 'ocr', 'done', $unknown::jsonb)""".update.written,
            sql"""UPDATE manager_items SET status = 'resting' WHERE id = 5""".update.written,
            sql"""UPDATE goals SET status = 'abandoned' WHERE slug = 'ab'""".update.written
          )
        )
      )
      assertEquals(written, Right((1, 1, 1)))
      assertEquals(service.starts(Set(AgentRun.Id("zz-ocr"))), Right(Map.empty))
      assertEquals(
        service.items(review, articleReview, Set(kings)),
        Left[Problems, Nothing](
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), Schema.Column("status")))
        )
      )
      assertEquals(service.items(review, articleReview, Set(walls)).map(_.keySet), Right(Set(walls)))
      assertEquals(
        service.goals(Goal.Link.Kind.Article, Set(walls)),
        Left[Problems, Nothing](
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("goals"), Schema.Column("status")))
        )
      )
    }
