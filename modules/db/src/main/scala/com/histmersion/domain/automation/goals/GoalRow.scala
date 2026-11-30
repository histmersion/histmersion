package com.histmersion
package domain.automation.goals
import com.histmersion.util.database.RangeSql

import com.histmersion.config.*
import com.histmersion.domain.*

import com.augustnagro.magnum.*
import com.histmersion.util.database.given
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.api.automation.Creation
import com.histmersion.domain.automation.Goal
import com.histmersion.domain.KernelTransformers.given
import com.histmersion.util.database.Jsonb
import io.scalaland.chimney.dsl.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private given DbCodec[Creation] = Jsonb.codec(Creation(Creation.Unreadable))

final private[histmersion] case class GoalRow(
    slug: GoalRow.Slug,
    title: GoalRow.Title,
    status: GoalRow.Status,
    notes: Option[GoalRow.Notes],
    tags: List[GoalRow.Tags],
    regions: List[GoalRow.Regions],
    periodStart: Option[DeepTime.SignedYear],
    periodEnd: Option[DeepTime.SignedYear],
    parentSlug: Option[GoalRow.ParentSlug],
    updatedAt: Option[GoalRow.UpdatedAt],
    creator: Option[Creation] = None,
    createdAt: Option[Creation.At] = None
) derives DbCodec:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def toDomain: Goal =
    Goal(
      Goal.Slug.stored(slug),
      Goal.Title(title.value),
      Goal.Status.Wire(status.value),
      notes.map(n => Goal.Notes(n.value)),
      tags.map(t => Goal.Tags(t.value)),
      regions.map(r => Goal.Regions(r.value)),
      periodStart.map(Year.stored(_)),
      periodEnd.map(Year.stored(_)),
      parentSlug.map(Goal.Slug.stored(_)),
      updatedAt.map(u => Goal.UpdatedAt(u.value)),
      creator.map(_.transformInto[Creator.Recorded]),
      createdAt.map(a => Creator.Recorded.At(a.value))
    )

object GoalRow:
  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]
  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type Status = Status.T
  object Status extends Newtype[String, Pure]
  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]
  type Tags = Tags.T
  object Tags extends Newtype[String, Pure]
  type Regions = Regions.T
  object Regions extends Newtype[String, Pure]
  type ParentSlug = ParentSlug.T
  object ParentSlug extends Newtype[String, Pure]
  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]
