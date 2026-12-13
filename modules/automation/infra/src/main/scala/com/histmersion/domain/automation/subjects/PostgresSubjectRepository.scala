package com.histmersion
package domain.automation.subjects

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresSubjectRepository extends Subject.Repository:
  def allowance(now: Autopilot.Time)(using ReadTx): Either[Problems, Autopilot.Facts] =
    for
      switches <- sql"""SELECT enabled, drain_since IS NOT NULL FROM agent_autopilot ORDER BY id"""
        .query[(Autopilot.Enabled, Autopilot.Draining)]
        .rows
      backlog <- sql"""SELECT count(*)::int FROM manager_items
        WHERE kind = ${Item.Kind("oa-ingest")} AND status = ${Item.Status.Pending.wire}""".query[Autopilot.Count].rows
      ingested <- sql"""SELECT count(*)::int FROM manager_events
        WHERE kind = ${Item.Kind("ingested")} AND at >= ${Autopilot.Time.dayStart(now)}""".query[Autopilot.Count].rows
      switch <- switches.headOption.toRight(
        NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_autopilot"), Schema.Column("id")))
      )
      pending <- backlog.headOption.toRight(
        NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), Schema.Column("id")))
      )
      spent <- ingested.headOption.toRight(
        NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_events"), Schema.Column("id")))
      )
    yield Autopilot.Facts(Autopilot.Switch(switch._1, switch._2), backlog = pending, ingested = spent)

  def goal(slug: Goal.Slug)(using ReadTx): Either[Problems, Option[Goal]] =
    sql"""SELECT slug, title, status FROM goals WHERE slug = $slug ORDER BY slug COLLATE "C""""
      .query[(Goal.Slug, Goal.Title, Goal.Status.Wire)]
      .rows
      .flatMap { rows =>
        val parsed = rows.map((slug, title, status) => Goal.Status.read(status).map(Goal(slug, title, _)))
        Either.cond(
          parsed.forall(_.isDefined),
          parsed.flatten.headOption,
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("goals"), Schema.Column("status")))
        )
      }

  def links(slug: Goal.Slug)(using ReadTx): Either[Problems, Vector[Goal.Link]] =
    sql"""SELECT kind, ref FROM goal_links WHERE goal_slug = $slug ORDER BY kind COLLATE "C", ref COLLATE "C""""
      .query[(Goal.Link.Kind.Wire, Subject)]
      .rows
      .flatMap { rows =>
        val parsed = rows.map((kind, ref) => Goal.Link.Kind.read(kind).map(Goal.Link(slug, _, ref)))
        Either.cond(
          parsed.forall(_.isDefined),
          parsed.flatten,
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("goal_links"), Schema.Column("kind")))
        )
      }

  def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject])(using
      ReadTx
  ): Either[Problems, Vector[Item]] =
    val wanted = targets.toVector
    sql"""SELECT id, manager_id, kind, target, status, outcome, attempts, run_id, updated_at FROM manager_items
           WHERE manager_id = $manager AND kind = $kind AND target = ANY($wanted::text[])
           ORDER BY target COLLATE "C", id"""
      .query[
        (
            (Item.Id, Item.Manager, Item.Kind),
            (Subject, Item.Status.Wire, Option[Item.Outcome]),
            (Item.Attempts, Option[AgentRun.Id], Item.Time)
        )
      ]
      .rows
      .flatMap(found =>
        val read = found.map { case ((id, manager, kind), (target, status, outcome), (attempts, run, updated)) =>
          Item.Status
            .read(status)
            .map(known =>
              Item(
                id = id,
                manager = manager,
                kind = kind,
                target = target,
                status = known,
                outcome = outcome,
                attempts = attempts,
                run = run,
                updated = updated
              )
            )
        }
        Either.cond(
          read.forall(_.isDefined),
          read.flatten,
          NonEmptyVector
            .one(DatabaseProblem.Unreadable(PostgresSubjectRepository.items, PostgresSubjectRepository.status))
        )
      )

  def steps(runs: Set[AgentRun.Id])(using ReadTx): Either[Problems, Vector[AgentRun.Step]] =
    val wanted = runs.toVector
    sql"""SELECT job_id, name FROM agent_steps WHERE job_id = ANY($wanted::text[]) AND name LIKE ${AgentRun.Step.Name.snapshots}
           ORDER BY job_id COLLATE "C", seq, attempt"""
      .query[(AgentRun.Id, AgentRun.Step.Name)]
      .rows
      .map(_.map((run, name) => AgentRun.Step(run, name)))

  def runs(runs: Set[AgentRun.Id])(using ReadTx): Either[Problems, Vector[AgentRun]] =
    val wanted = runs.toVector
    sql"""SELECT id, created_at FROM jobs WHERE kind = ${AgentRun.Kind.agent} AND id = ANY($wanted::text[])
           ORDER BY id COLLATE "C""""
      .query[(AgentRun.Id, AgentRun.Start)]
      .rows
      .map(_.map((id, started) => AgentRun(id, started)))

  def linked(kind: Goal.Link.Kind, refs: Set[Subject])(using ReadTx): Either[Problems, Vector[Goal.Linked]] =
    val wanted = refs.toVector
    sql"""SELECT l.ref, g.slug, g.title, g.status FROM goal_links l JOIN goals g ON g.slug = l.goal_slug
           WHERE l.kind = ${kind.wire} AND l.ref = ANY($wanted::text[])
           ORDER BY l.ref COLLATE "C", g.slug COLLATE "C""""
      .query[(Subject, Goal.Slug, Goal.Title, Goal.Status.Wire)]
      .rows
      .flatMap(found =>
        val read = found.map((ref, slug, title, status) =>
          Goal.Status.read(status).map(known => Goal.Linked(ref, Goal(slug, title, known)))
        )
        Either.cond(
          read.forall(_.isDefined),
          read.flatten,
          NonEmptyVector
            .one(DatabaseProblem.Unreadable(PostgresSubjectRepository.goals, PostgresSubjectRepository.status))
        )
      )

  def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject])(using ReadTx): Either[Problems, Vector[Approval]] =
    val (asked, about) = (kinds.toVector, subjects.toVector)
    sql"""SELECT id, kind, subject, state FROM approvals
           WHERE state = ${Approval.State.open} AND kind = ANY($asked::text[]) AND subject = ANY($about::text[])
           ORDER BY id"""
      .query[(Approval.Id, Approval.Kind, Subject, Approval.State)]
      .rows
      .map(_.map((id, kind, subject, state) => Approval(id, kind, subject, state)))

object PostgresSubjectRepository:
  private def items: Schema.Table = Schema.Table("manager_items")
  private def goals: Schema.Table = Schema.Table("goals")
  private def status: Schema.Column = Schema.Column("status")
