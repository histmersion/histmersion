package com.histmersion
package domain.automation.stored

import domain.automation.goals.StoredGoal
import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.data.exchange.{Bundle, Carried, Span}
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final case class GoalRecordRow(
    uid: Id[Record],
    origin: Id[Origin],
    slug: Goal.Slug,
    title: Goal.Title,
    status: Goal.Status.Wire,
    notes: Option[StoredGoal.Notes],
    tags: Vector[StoredGoal.Tag],
    regions: Vector[StoredGoal.Region],
    periodNull: Boolean,
    start: Option[Year],
    end: Option[Year],
    parentUid: Option[Id[Record]],
    createdAt: Bundle.Time,
    updatedAt: Bundle.Time,
    plan: Option[String],
    planApprovedAt: Option[Bundle.Time],
    budgetUsd: Option[StoredGoal.Budget],
    creator: String
):
  def model(links: Vector[StoredGoal.Link], schedules: Vector[StoredGoal.Schedule]): Either[Problems, StoredGoal] =
    for
      known <- Goal.Status.read(status).toRight(GoalRecordRow.invalid(Schema.Column("status")))
      by <- StoredCreator.read(creator).toRight(GoalRecordRow.invalid(Schema.Column("creator")))
      span <- if periodNull then Right(None) else Span.from(start = start, end = end).map(Some(_))
      parsed <- plan match
        case None           => Right(None)
        case Some(document) =>
          WorkProposal.plan(document).map(Some(_)).toRight(GoalRecordRow.invalid(Schema.Column("plan")))
    yield StoredGoal(
      Goal(slug, title, known),
      Carried.Mark(uid, origin, updatedAt, by),
      createdAt,
      notes,
      tags,
      regions,
      span,
      parentUid,
      parsed,
      planApprovedAt,
      budgetUsd,
      links,
      schedules
    )

object GoalRecordRow:
  type Columns = (
      (Id[Record], Id[Origin], Goal.Slug, Goal.Title),
      (Goal.Status.Wire, Option[StoredGoal.Notes], Vector[StoredGoal.Tag], Vector[StoredGoal.Region]),
      (Boolean, Option[Year], Option[Year], Option[Id[Record]]),
      ((Bundle.Time, Bundle.Time, Option[String], Option[Bundle.Time]), (Option[StoredGoal.Budget], String))
  )
  def fromTuple(value: Columns): GoalRecordRow = GoalRecordRow(
    value._1._1,
    value._1._2,
    value._1._3,
    value._1._4,
    value._2._1,
    value._2._2,
    value._2._3,
    value._2._4,
    value._3._1,
    start = value._3._2,
    end = value._3._3,
    value._3._4,
    createdAt = value._4._1._1,
    updatedAt = value._4._1._2,
    value._4._1._3,
    value._4._1._4,
    value._4._2._1,
    value._4._2._2
  )
  def invalid(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("goals"), column))
  def selected: Frag = sql"""SELECT g.uid, g.origin, g.slug, g.title, g.status, g.notes, g.tags, g.regions,
    g.period IS NULL, lower(g.period), upper(g.period) - 1, p.uid, g.created_at, g.updated_at,
    g.plan::text, g.plan_approved_at, g.budget_usd, g.creator::text FROM goals g LEFT JOIN goals p ON p.slug = g.parent_slug"""
