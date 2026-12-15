package com.histmersion
package server

import domain.automation.stored.WorkProposal
import domain.automation.subjects.{OpenWork, OpenWorkService, PostgresOpenWorkRepository}
import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString

final class PostgresOpenWorkServiceSuite extends OpenWorkServiceContract:
  private def proposal(decision: OpenWork.Decision): String = decision.plan match
    case None       => writeToString(WorkProposal(evidence = decision.evidence, quote = decision.quote))
    case Some(plan) =>
      writeToString(
        WorkProposal.Plan(
          plan.goal,
          plan.rationale,
          plan.subGoals.map(g => WorkProposal.SubGoal(g.slug, g.title, g.notes, g.tags)),
          queries = plan.queries,
          plan.works.map(w =>
            WorkProposal.Work(w.doi, w.title, w.year, w.authors, w.citekey, inCorpus = w.inCorpus, isOa = w.isOa, w.why)
          ),
          dropped = plan.dropped
        )
      )

  private def seeded(snapshot: OpenWork.Snapshot)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"SET LOCAL session_replication_role = replica".update.written
    snapshot.decisions.foreach { d =>
      val _ = sql"""INSERT INTO approvals(id, job_id, kind, citekey, status, current_status, edge_kind, target,
        proposal, state, note, result, created_at, decided_at, subject, creator)
        VALUES (${d.id}, ${d.run}, ${d.kind}, ${d.citekey}, ${d.status}, ${d.current}, ${d.edgeKind}, ${d.target},
        ${proposal(d)}::jsonb, 'open', ${d.note}, ${d.result}, ${d.created}, ${d.decided}, ${d.subject}, ${StoredCreator
          .written(d.creator)}::jsonb)""".update.written
    }
    snapshot.tasks.foreach { t =>
      val actor = if t.actor == OpenWork.Actor.Agents then OpenWork.Text("agents") else OpenWork.Text("person")
      val _ = sql"""INSERT INTO queue_items(id, list, text, actor, creator, goal_slug)
        VALUES (${t.id}, 'tasks', ${t.text}, $actor, ${StoredCreator.written(
          t.creator
        )}::jsonb, ${t.goal})""".update.written
    }
    snapshot.runs.foreach { r =>
      val _ = sql"""INSERT INTO jobs(id, kind, status, pipeline, resume_at, created_at, updated_at, creator)
        VALUES (${r.run}, 'agent', 'paused', ${r.pipeline}, ${r.resumes}, ${r.created}, ${r.updated},
        ${StoredCreator.written(OpenWorkServiceContract.creator)}::jsonb)""".update.written
    }
    Right(())

  protected def withService[A](snapshot: OpenWork.Snapshot)(use: OpenWorkService => A): A =
    TestDatabase.scratch("a4_open_work", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("a4-open-work")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor.write(seeded(snapshot)).getOrElse(fail("seed"))
        use(OpenWorkService(database.transactor, PostgresOpenWorkRepository()))
      }
    }
