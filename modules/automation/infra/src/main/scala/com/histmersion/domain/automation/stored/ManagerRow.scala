package com.histmersion
package domain.automation.stored

import domain.automation.managers.{Cron, Manager}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

private[automation] object ManagerRow:
  type Columns = (
      (Manager.Id, ManagerKindDefinition.Kind, Option[Goal.Slug], Manager.State.Wire),
      (Manager.PauseRuns, String, Option[Manager.StatusLine], Option[Cron.Text]),
      (Option[Cron.Time], Manager.Time, Manager.Time, String)
  )

  def selected: Frag =
    sql"""SELECT id, kind, goal_slug, state, pause_runs, config::text, status_note, cron, next_tick_at, created_at,
      updated_at, creator::text FROM agent_managers"""

  def model(row: Columns): Either[Problems, Manager] =
    val ((id, kind, goal, state), (pauseRuns, config, status, cron), (nextTick, created, updated, creator)) = row
    for
      known <- Manager.State.read(state).toRight(invalid(Schema.Column("state")))
      settings <- ConfigDocument.read(config, Schema.Table("agent_managers"), Schema.Column("config"))
      by <- StoredCreator.read(creator).toRight(invalid(Schema.Column("creator")))
    yield Manager(
      id,
      kind,
      goal,
      known,
      pauseRuns,
      settings,
      status,
      cron,
      nextTick,
      created = created,
      updated = updated,
      by
    )

  private def invalid(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_managers"), column))
