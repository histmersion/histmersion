package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

private[automation] object EventRow:
  type Columns = (
      (Manager.Event.Id, Manager.Id, Option[Manager.Item.Id], Option[Id[RunJobs.Row]]),
      (Manager.Time, Manager.Event.Kind.Wire, Manager.Event.Text)
  )

  def selected: Frag = sql"SELECT id, manager_id, item_id, run_id::uuid, at, kind, text FROM manager_events"

  def model(row: Columns): Either[Problems, Manager.Event] =
    val ((id, manager, item, run), (at, kind, text)) = row
    Manager.Event.Kind
      .read(kind)
      .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_events"), Schema.Column("kind"))))
      .map(known => Manager.Event(id, manager, item, run, at, known, text))
