package com.histmersion
package domain.automation.focus

import domain.automation.subjects.Goal
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.{sql, Frag}

final class PostgresFocusRepository extends FocusService.Repository:
  private type Stored = (
      (Goal.Slug, Boolean, Boolean, GoalFocus.Level),
      (Option[GoalFocus.At], Option[FocusService.Why], Option[GoalFocus.At], Option[FocusService.Why])
  )

  private def columns: Frag = sql"slug, active, pinned, priority, since, why, left_at, left_why"

  private def decoded(stored: Stored): FocusService.Row =
    val ((goal, active, pinned, priority), (since, why, left, leftWhy)) = stored
    FocusService.Row(
      goal = goal,
      active = if active then GoalFocus.Active.Active else GoalFocus.Active.Inactive,
      pin = if pinned then GoalFocus.Pin.Pinned else GoalFocus.Pin.Unpinned,
      priority = priority,
      since = since,
      why = why,
      left = left,
      leftWhy = leftWhy
    )

  def rows(using ReadTx): Either[Problems, Vector[FocusService.Row]] =
    sql"""SELECT $columns FROM goal_focus ORDER BY slug COLLATE "C"""".query[Stored].rows.map(_.map(decoded))

  def locked(goal: Goal.Slug)(using WriteTx): Either[Problems, Option[FocusService.Row]] =
    sql"SELECT $columns FROM goal_focus WHERE slug = $goal FOR UPDATE"
      .query[Stored]
      .rows
      .map(_.headOption.map(decoded))

  def claimed(goal: Goal.Slug)(using WriteTx): Either[Problems, FocusService.Row] =
    val _ = sql"INSERT INTO goal_focus (slug) VALUES ($goal) ON CONFLICT (slug) DO NOTHING".update.written
    locked(goal).map(_.getOrElse(FocusService.Row.fresh(goal)))

  def written(found: FocusService.Row)(using WriteTx): Either[Problems, FocusService.Row] =
    val active = found.active == GoalFocus.Active.Active
    val pinned = found.pin == GoalFocus.Pin.Pinned
    val _ = sql"""INSERT INTO goal_focus (slug, active, pinned, priority, since, why, left_at, left_why, updated_at)
      VALUES (${found.goal}, $active, $pinned, ${found.priority}, ${found.since}, ${found.why}, ${found.left},
        ${found.leftWhy}, now())
      ON CONFLICT (slug) DO UPDATE SET active = EXCLUDED.active, pinned = EXCLUDED.pinned,
        priority = EXCLUDED.priority, since = EXCLUDED.since, why = EXCLUDED.why, left_at = EXCLUDED.left_at,
        left_why = EXCLUDED.left_why, updated_at = now()""".update.written
    Right(found)

  def max(using ReadTx): Either[Problems, Option[GoalFocus.Count]] =
    sql"SELECT max_active_goals FROM agent_autopilot WHERE id"
      .query[Option[GoalFocus.Count]]
      .rows
      .map(_.flatten.headOption)

  def capped(max: Option[GoalFocus.Count])(using WriteTx): Either[Problems, Option[GoalFocus.Count]] =
    val _ = sql"""INSERT INTO agent_autopilot (id, max_active_goals) VALUES (true, $max)
      ON CONFLICT (id) DO UPDATE SET max_active_goals = EXCLUDED.max_active_goals""".update.written
    Right(max)
