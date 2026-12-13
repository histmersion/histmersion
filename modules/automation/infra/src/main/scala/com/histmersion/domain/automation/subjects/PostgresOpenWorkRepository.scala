package com.histmersion
package domain.automation.subjects

import domain.automation.stored.{DecisionRow, WorkProposal}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresOpenWorkRepository extends OpenWork.Repository:
  private def unreadable(table: Schema.Table, column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table, column))

  def read(now: OpenWork.Time)(using ReadTx): Either[Problems, OpenWork.Snapshot] =
    for
      decisions <- sql"""SELECT a.id, a.job_id, a.kind, a.citekey, a.status, a.current_status,
        a.edge_kind, a.target, a.proposal::text, a.note, a.result, a.created_at, a.decided_at,
        a.subject, a.creator::text, m.config::text
        FROM approvals a LEFT JOIN jobs j ON j.id = a.job_id LEFT JOIN agent_managers m ON m.id = j.manager_id
        WHERE a.state = ${Approval.State.open} ORDER BY a.created_at DESC, a.id DESC LIMIT 1000"""
        .query[DecisionRow.Tuple]
        .rows
      parsed = decisions.map(DecisionRow.of).map(_.domain)
      _ <- Either.cond(parsed.forall(_.isDefined), (), unreadable(Schema.Table("approvals"), Schema.Column("proposal")))
      tasks <- sql"""SELECT id, text, actor, creator::text, goal_slug FROM queue_items
        WHERE list = ${OpenWork.Text("tasks")} AND status = ${OpenWork.Text("open")} ORDER BY id"""
        .query[((OpenWork.Number, OpenWork.Text, Option[OpenWork.Text]), (String, Option[Goal.Slug]))]
        .rows
      readTasks = tasks.map { case ((id, text, actor), (creator, goal)) =>
        StoredCreator
          .read(creator)
          .map(by =>
            OpenWork.Task(
              id,
              text,
              if actor.contains(OpenWork.Text("agents")) then OpenWork.Actor.Agents else OpenWork.Actor.Owner,
              by,
              goal
            )
          )
      }
      _ <- Either.cond(
        readTasks.forall(_.isDefined),
        (),
        unreadable(Schema.Table("queue_items"), Schema.Column("creator"))
      )
      runs <- sql"""SELECT id, pipeline, error::text, resume_at, updated_at, created_at FROM jobs
        WHERE kind = ${AgentRun.Kind.agent} AND status = ${OpenWork.Text("paused")}
          AND (resume_at IS NULL OR resume_at > $now)
        ORDER BY updated_at, created_at, id COLLATE "C""""
        .query[
          ((AgentRun.Id, Option[OpenWork.Text], Option[String]), (Option[OpenWork.Time], OpenWork.Time, OpenWork.Time))
        ]
        .rows
      readRuns = runs.map { case ((id, pipeline, error), (resumes, updated, created)) =>
        for
          pipeline <- pipeline
          issues <- error.fold[Option[Vector[OpenWork.Issue]]](Some(Vector.empty))(WorkProposal.issues)
        yield OpenWork.Paused(
          id,
          pipeline,
          issues.headOption,
          resumes,
          updated = updated,
          created = created,
          if resumes.isDefined || (issues.size == 1 && issues.exists(_.actor == OpenWork.Actor.Agents))
          then OpenWork.Actor.Agents
          else OpenWork.Actor.Owner
        )
      }
      _ <- Either.cond(readRuns.forall(_.isDefined), (), unreadable(Schema.Table("jobs"), Schema.Column("error")))
    yield OpenWork.Snapshot(parsed.flatten, readTasks.flatten, readRuns.flatten)
