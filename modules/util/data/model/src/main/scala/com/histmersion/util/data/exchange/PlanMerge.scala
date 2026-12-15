package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.data.exchange.Entry as CarriedEntry
import util.identity.Record

final case class PlanMerge(
    folds: Vector[PlanFolds.Fold],
    renames: Vector[PlanMerge.Rename],
    replacements: Vector[BundlePlan.Line],
    overrides: Map[Id[Record], BundlePlan.Decision],
    entries: Vector[PlanMerge.Entry],
    effects: Vector[PlanMerge.Entry],
    information: Vector[PlanQuestions.Text],
    notes: Vector[PlanQuestions.Text]
):
  def followedBy(other: PlanMerge): PlanMerge = PlanMerge(
    folds = folds ++ other.folds,
    renames = renames ++ other.renames,
    replacements =
      replacements.filterNot(line => other.replacements.exists(_.foreign == line.foreign)) ++ other.replacements,
    overrides = overrides ++ other.overrides,
    entries = entries ++ other.entries,
    effects = effects ++ other.effects,
    information = information ++ other.information,
    notes = notes ++ other.notes
  )

object PlanMerge:
  final case class Rename(uid: Id[Record], kind: Kind, from: PlanRelabels.Label, to: PlanRelabels.Label)
      derives CanEqual
  final case class Entry(name: CarriedEntry.Name, payload: Bundle.Payload) derives CanEqual

  def empty: PlanMerge = PlanMerge(
    folds = Vector.empty,
    renames = Vector.empty,
    replacements = Vector.empty,
    overrides = Map.empty,
    entries = Vector.empty,
    effects = Vector.empty,
    information = Vector.empty,
    notes = Vector.empty
  )
