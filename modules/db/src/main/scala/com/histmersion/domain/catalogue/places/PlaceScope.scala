package com.histmersion
package domain.catalogue.places

import com.histmersion.util.database.given

import com.histmersion.config.*
import com.histmersion.domain.*

import com.augustnagro.magnum.*
import com.histmersion.domain.catalogue.Place
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class PlaceScope(
    byValue: Map[PlaceScope.Value, List[Place.Id]],
    labels: Map[PlaceScope.Value, PlaceRepo.Label] = Map.empty
):
  def idsFor(value: PlaceScope.Value): Option[List[Place.Id]] = byValue.get(value).filter(_.nonEmpty)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def labelFor(value: PlaceScope.Value): PlaceRepo.Label =
    labels.getOrElse(value, PlaceRepo.Label(value.value))
  def isEmpty: Boolean = byValue.isEmpty
  def nonEmpty: Boolean = !isEmpty

object PlaceScope:
  type Value = Value.T
  object Value extends Newtype[String, Pure]

  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type IdsForValue = Value
  val IdsForValue: Value.type = Value
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type LabelForValue = Value
  val LabelForValue: Value.type = Value
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type ByValueKey = Value
  val ByValueKey: Value.type = Value
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type LabelsKey = Value
  val LabelsKey: Value.type = Value
  export Place.Id as ByValueValue
  export PlaceRepo.Label as LabelsValue

  val empty: PlaceScope = PlaceScope(Map.empty)
