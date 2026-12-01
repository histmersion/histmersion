package com.histmersion
package domain.catalogue.places
import com.histmersion.util.problem.Problem

import com.histmersion.api.catalogue.Period
import com.histmersion.domain.catalogue.Place
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.catalogue.Place.Rationale as PlaceRationale
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final private[catalogue] case class HeldOverride(
    placeId: Place.Id,
    kind: Option[HeldOverride.Kind],
    period: Option[(Option[HeldOverride.Bound.Start], Option[HeldOverride.Bound.End])],
    reason: Option[PlaceRationale],
    sourceKind: HeldOverride.SourceKind,
    sourcePeriod: Option[Period],
    updatedAt: HeldOverride.UpdatedAt
)

private[catalogue] object HeldOverride:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  object Bound:
    type Start = Start.T
    object Start extends Newtype[Long, Pure]
    type End = End.T
    object End extends Newtype[Long, Pure]
  type SourceKind = SourceKind.T
  object SourceKind extends Newtype[String, Pure]
  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]
