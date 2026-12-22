package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

private[automation] object HintRow:
  type Columns = (
      (Manager.Hint.Id, Manager.Id, Option[Manager.Item.Id], Manager.Hint.Text),
      (Option[String], Manager.Hint.Author, Boolean),
      (Manager.Time, Option[Manager.Time], String)
  )

  def selected: Frag =
    sql"""SELECT id, manager_id, item_id, text, effect::text, author, standing, created_at, retired_at, creator::text
      FROM manager_hints"""

  def model(row: Columns): Either[Problems, Manager.Hint] =
    val ((id, manager, item, text), (effect, author, standing), (created, retired, creator)) = row
    for
      proposed <- effect.fold[Either[Problems, Option[Manager.Hint.Effect]]](Right(None))(document =>
        HintEffectDocument.read(document).map(Some(_))
      )
      by <- StoredCreator
        .read(creator)
        .toRight(
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_hints"), Schema.Column("creator")))
        )
    yield Manager.Hint(
      id = id,
      manager = manager,
      item = item,
      text = text,
      effect = proposed,
      author = author,
      standing = if standing then Manager.Hint.Standing.Standing else Manager.Hint.Standing.Once,
      created = created,
      retired = retired,
      creator = by
    )
