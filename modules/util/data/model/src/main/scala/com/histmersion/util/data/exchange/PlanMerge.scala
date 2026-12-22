package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import kernel.Newtype
import util.data.exchange.Entry as CarriedEntry
import util.identity.{Origin, Record}

import io.github.iltotore.iron.constraint.any.Pure

final case class PlanMerge(
    folds: Vector[PlanFolds.Fold],
    renames: Vector[PlanMerge.Rename],
    replacements: Vector[BundlePlan.Line],
    overrides: Map[Id[Record], BundlePlan.Decision],
    entries: Vector[PlanMerge.Entry],
    effects: PlanMerge.Effects,
    information: Vector[PlanQuestions.Text],
    notes: Vector[PlanQuestions.Text],
    requirements: Vector[PlanMerge.Requirement] = Vector.empty,
    notices: Vector[PlanQuestions.Text] = Vector.empty,
    omittedAliases: Vector[PlanMerge.OmittedAlias] = Vector.empty
):
  def followedBy(other: PlanMerge): PlanMerge = PlanMerge(
    folds = folds ++ other.folds,
    renames = renames ++ other.renames,
    replacements =
      replacements.filterNot(line => other.replacements.exists(_.foreign == line.foreign)) ++ other.replacements,
    overrides = overrides ++ other.overrides,
    entries = entries ++ other.entries,
    effects = effects.followedBy(other.effects),
    information = information ++ other.information,
    notes = notes ++ other.notes,
    requirements = requirements ++ other.requirements,
    notices = notices ++ other.notices,
    omittedAliases = (omittedAliases ++ other.omittedAliases).distinct
  )

object PlanMerge:
  enum Requirement derives CanEqual:
    case Merge(foreign: Id[Record])
    case Renumber(kind: Kind, from: PlanRelabels.Label, to: PlanRelabels.Label)
  enum Side derives CanEqual:
    case Local, Incoming
  final case class Rename(
      uid: Id[Record],
      kind: Kind,
      from: PlanRelabels.Label,
      to: PlanRelabels.Label,
      side: Side = Side.Local
  ) derives CanEqual
  final case class Entry(name: CarriedEntry.Name, payload: Bundle.Payload) derives CanEqual
  final case class OmittedAlias(
      entry: CarriedEntry.Name,
      name: PlanRelabels.Label,
      record: Id[Record],
      created: Bundle.Time
  ) derives CanEqual

  enum Count derives CanEqual:
    case SourcesMerged, SourcesByScore, SourcesRenamed, Aliases, FindingsMerged, AssetsMerged,
      AttestationsReanchored, AttestationsDropped, SelfLoopsDropped, ArticlesThreeWay, ArticlesFastForward,
      ArticlesBoth, ArticlesFromFile, EventsMerged, GoalsMerged, QueueMerged, Redirects, PlacesMerged, PeriodsMerged

  final case class Version(
      article: Id[Record],
      body: Diff3.Text,
      summary: Option[PlanQuestions.Text],
      versionOf: Bundle.Time
  ) derives CanEqual
  enum AnchorAction derives CanEqual:
    case Keep, Drop
  type Chunk = Chunk.T
  object Chunk extends Newtype[Int, Pure]
  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]
  final case class Location(start: Offset, end: Offset) derives CanEqual
  final case class Anchor(
      uid: Id[Record],
      anchor: Option[Location],
      chunk: Option[Chunk],
      action: AnchorAction
  ) derives CanEqual
  final case class Tombstone(uid: Id[Record], kind: Kind, origin: Id[Origin]) derives CanEqual
  final case class BodyRename(from: PlanRelabels.Label, to: PlanRelabels.Label) derives CanEqual
  final case class Effects(
      snapshots: Set[Id[Record]],
      versions: Vector[Version],
      copies: Vector[BundlePlan.Line],
      anchors: Vector[Anchor],
      tombstones: Vector[Tombstone],
      bodyRenames: Map[Id[Record], Vector[BodyRename]],
      reviews: Vector[PlanRelabels.Label],
      touch: Set[Id[Record]],
      tally: Vector[Count]
  ) derives CanEqual:
    def followedBy(other: Effects): Effects = Effects(
      snapshots = snapshots ++ other.snapshots,
      versions = versions ++ other.versions,
      copies = copies ++ other.copies,
      anchors = anchors ++ other.anchors,
      tombstones = tombstones ++ other.tombstones,
      bodyRenames = (bodyRenames.keySet ++ other.bodyRenames.keySet)
        .map(uid => uid -> (bodyRenames.getOrElse(uid, Vector.empty) ++ other.bodyRenames.getOrElse(uid, Vector.empty)))
        .toMap,
      reviews = (reviews ++ other.reviews).distinct,
      touch = touch ++ other.touch,
      tally = tally ++ other.tally
    )
  object Effects:
    def empty: Effects = Effects(
      snapshots = Set.empty,
      versions = Vector.empty,
      copies = Vector.empty,
      anchors = Vector.empty,
      tombstones = Vector.empty,
      bodyRenames = Map.empty,
      reviews = Vector.empty,
      touch = Set.empty,
      tally = Vector.empty
    )

  def empty: PlanMerge = PlanMerge(
    folds = Vector.empty,
    renames = Vector.empty,
    replacements = Vector.empty,
    overrides = Map.empty,
    entries = Vector.empty,
    effects = Effects.empty,
    information = Vector.empty,
    notes = Vector.empty
  )
