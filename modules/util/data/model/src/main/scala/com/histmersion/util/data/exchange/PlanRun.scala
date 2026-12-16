package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.registry.Contribution
import util.identity.{Record, Tombstone}

trait PlanRun:
  def owner: Contribution.Owner
  def foreign: Vector[BundlePlan.Line]
  def local: Vector[BundlePlan.Line]
  def labels: Map[Kind, Set[PlanRelabels.Label]]
  def bodies: Map[Bundle.Digest, Diff3.Text]
  def reference: Option[Bundle.Reference] = None
  def fragments: Map[Bundle.Digest, Vector[Diff3.Text]] = Map.empty
  def relabels: Map[PlanRelabels.Label, PlanRelabels.Label] = Map.empty
  def identities: Set[Id[Record]] = Set.empty
  def tombstones: Vector[Tombstone] = Vector.empty
  def projected: Either[Problems, Vector[PlanMerge.Entry]] = Right(Vector.empty)
  def preview: Either[Problems, Vector[PlanMerge.Entry]] = projected
  def skippedAliases: Set[PlanRelabels.Label] = Set.empty
  def sketchesWanted(input: MergePlanner.Input): Set[Bundle.Digest] =
    val _ = input
    Set.empty
  def bodiesWanted(pairs: Vector[SourcePair]): Set[Bundle.Digest] =
    val _ = pairs
    Set.empty
  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed]
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun]
  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun]
  def matches(input: MergePlanner.Input): Vector[SourcePair]
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue]
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue]
  def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    val owned = foreign.map(_.foreign).toSet
    context.rows.filter(row => owned(row.line.foreign) && row.decision == BundlePlan.Decision.Conflict).map { row =>
      val deleted = row.line.presence == BundlePlan.Presence.Deleted
      val kind = if deleted then PlanQuestions.Kind.DeletedThereChangedHere else PlanQuestions.Kind.ChangedBothSides
      val alternatives = Vector(PlanQuestions.Alternative.KeepLeft, PlanQuestions.Alternative.KeepRight)
      PlanQuestions.Issue(
        PlanQuestions.Id.of(
          kind,
          row.line.kind,
          right = Vector(row.line.foreign),
          left = Vector(row.line.uid),
          rightRev = row.line.foreignRev,
          leftRev = row.localRev.getOrElse(BundlePlan.Rev("")),
          PlanQuestions.Text("")
        ),
        kind,
        row.line.kind,
        PlanQuestions.Severity.Blocking,
        if deleted then PlanQuestions.Text("deleted in the bundle, changed here since the last import")
        else PlanQuestions.Text("changed on both sides since the last import"),
        left = Some(PlanQuestions.Side(row.line.uid, row.line.label, Vector.empty)),
        right = Option.when(!deleted)(
          PlanQuestions.Side(
            row.line.foreign,
            context.input.runs.foreign.find(_.foreign == row.line.foreign).fold(row.line.label)(_.label),
            Vector.empty
          )
        ),
        Vector.empty,
        alternatives,
        None,
        None,
        None,
        alternatives.toSet
      )
    }
  def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] = None
  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed]

object PlanRun:
  final case class Changed(next: PlanRun, merge: PlanMerge)
