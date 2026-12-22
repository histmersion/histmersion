package com.histmersion
package domain.automation.managers

import domain.automation.subjects.Goal
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresScheduleRepository extends ScheduleService.Repository:
  private def swept = sql"kind IN (${Schedules.Sweep.Acquisition.wire}, ${Schedules.Sweep.Currency.wire})"

  private def decoded(
      found: Either[
        Problems,
        Vector[
          (
              (Goal.Slug, Manager.Config.Sweep, Cron.Text),
              (Manager.Config.Flag, Option[Manager.Config.Usd], Option[Cron.Time])
          )
        ]
      ]
  ): Either[Problems, Vector[Schedules.Legacy]] =
    found.flatMap { rows =>
      val read = rows.map { case ((goal, wire, cron), (enabled, budget, next)) =>
        Schedules.Sweep
          .read(wire)
          .map(Schedules.Legacy(goal, _, cron, enabled, budget, next))
          .toRight(DatabaseProblem.Unreadable(Schema.Table("goal_schedules"), Schema.Column("kind")))
      }
      NonEmptyVector
        .from(read.flatMap(_.left.toOption))
        .toLeft(read.flatMap(_.toOption).sortBy(found => (found.goal, found.sweep.ordinal)))
    }

  def goals(using ReadTx): Either[Problems, Vector[Goal.Slug]] =
    sql"""SELECT goal_slug FROM goal_schedules WHERE $swept GROUP BY goal_slug
      ORDER BY goal_slug COLLATE "C"""".query[Goal.Slug].rows

  def listed(goal: Option[Goal.Slug])(using ReadTx): Either[Problems, Vector[Schedules.Legacy]] =
    decoded(
      sql"""SELECT goal_slug, kind, cron, enabled, budget_usd::float8, next_run_at FROM goal_schedules
        WHERE $swept AND ($goal::text IS NULL OR goal_slug = $goal)
        ORDER BY goal_slug COLLATE "C", kind COLLATE "C""""
        .query[
          (
              (Goal.Slug, Manager.Config.Sweep, Cron.Text),
              (Manager.Config.Flag, Option[Manager.Config.Usd], Option[Cron.Time])
          )
        ]
        .rows
    )

  def taken(goal: Goal.Slug)(using WriteTx): Either[Problems, Vector[Schedules.Legacy]] =
    decoded(
      sql"""DELETE FROM goal_schedules WHERE goal_slug = $goal AND $swept
        RETURNING goal_slug, kind, cron, enabled, budget_usd::float8, next_run_at"""
        .query[
          (
              (Goal.Slug, Manager.Config.Sweep, Cron.Text),
              (Manager.Config.Flag, Option[Manager.Config.Usd], Option[Cron.Time])
          )
        ]
        .rows
    )

  def removed(goal: Goal.Slug, sweep: Schedules.Sweep)(using WriteTx): Either[Problems, ScheduleService.Removal] =
    val count = sql"DELETE FROM goal_schedules WHERE goal_slug = $goal AND kind = ${sweep.wire}".update.written
    Right(if count > 0 then ScheduleService.Removal.Removed else ScheduleService.Removal.Kept)
