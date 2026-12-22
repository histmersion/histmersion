package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

private[automation] object ItemRow:
  type Columns = (
      (Manager.Item.Id, Manager.Id, ManagerKindDefinition.Item, Manager.Item.Target),
      (Manager.Item.Status.Wire, Manager.Item.Priority, Manager.Item.Attempts, Manager.Item.Failures),
      (Option[Id[RunJobs.Row]], Option[Id[RunJobs.Row]], Option[Manager.Time], Option[String]),
      ((String, Option[Manager.Item.Outcome]), (Manager.Item.Origin.Wire, Manager.Time, Manager.Time))
  )

  def selected: Frag =
    sql"""SELECT id, manager_id, kind, target, status, priority, attempts, failures, run_id::uuid, evaluated_run::uuid,
      not_before, hold::text, state::text, outcome, origin, created_at, updated_at FROM manager_items"""

  def model(row: Columns): Either[Problems, Manager.Item] =
    val (
      (id, manager, kind, target),
      (status, priority, attempts, failures),
      (run, evaluated, notBefore, hold),
      ((state, outcome), (origin, created, updated))
    ) = row
    for
      known <- Manager.Item.Status.read(status).toRight(invalid(Schema.Column("status")))
      from <- Manager.Item.Origin.read(origin).toRight(invalid(Schema.Column("origin")))
      held <- hold.fold[Either[Problems, Option[Manager.Item.Hold]]](Right(None))(document =>
        HoldDocument.read(document).map(Some(_))
      )
      kept <- ItemStateDocument.read(state)
    yield Manager.Item(
      id = id,
      manager = manager,
      kind = kind,
      target = target,
      status = known,
      priority = priority,
      attempts = attempts,
      failures = failures,
      run = run,
      evaluated = evaluated,
      notBefore = notBefore,
      hold = held,
      state = kept,
      outcome = outcome,
      origin = from,
      created = created,
      updated = updated
    )

  private def invalid(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), column))
