package com.histmersion
package domain.automation.goals

import com.histmersion.util.database.given
import com.augustnagro.magnum.DbCodec

import java.util.UUID
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
final private[histmersion] case class BGoalLinkRow(
    goalUid: UUID,
    kind: BGoalLinkRow.Kind,
    ref: BGoalLinkRow.Ref,
    refUid: Option[UUID],
    note: Option[BGoalLinkRow.Note],
    createdAt: BGoalLinkRow.CreatedAt
) derives DbCodec

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
object BGoalLinkRow:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Ref = Ref.T
  object Ref extends Newtype[String, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]
  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]
