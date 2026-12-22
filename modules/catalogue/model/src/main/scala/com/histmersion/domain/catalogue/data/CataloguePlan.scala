package com.histmersion
package domain.catalogue.data

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Diff3,
  Kind,
  MergePlanner,
  PairQuestions,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  PlanRun,
  PlanRuns,
  SourcePair
}
import util.data.registry.Contribution
import util.identity.Record

import hearth.kindlings.optics.syntax.*

final case class CataloguePlan(parts: PlanRuns, override val reference: Option[Bundle.Reference] = None)
    extends PlanRun:
  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = parts.foreign
  def local: Vector[BundlePlan.Line] = parts.local
  override def identities: Set[Id[Record]] = parts.identities
  def labels: Map[Kind, Set[PlanRelabels.Label]] =
    parts.runs.flatMap(_.labels.toVector).groupMapReduce(_._1)(_._2)(_ ++ _)
  def bodies: Map[Bundle.Digest, Diff3.Text] = parts.runs.flatMap(_.bodies.toVector).toMap
  override def sketchesWanted(input: MergePlanner.Input): Set[Bundle.Digest] =
    parts.runs.flatMap(_.sketchesWanted(input)).toSet
  override def bodiesWanted(pairs: Vector[SourcePair]): Set[Bundle.Digest] =
    parts.runs.flatMap(_.bodiesWanted(pairs)).toSet
  override def fragments: Map[Bundle.Digest, Vector[Diff3.Text]] = parts.runs.flatMap(_.fragments.toVector).toMap
  override def relabels: Map[PlanRelabels.Label, PlanRelabels.Label] = parts.relabels
  def matches(input: MergePlanner.Input): Vector[SourcePair] = parts.matches(input)
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = parts.sourceQuestions(context)
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = parts.ownedQuestions(context)
  override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = parts.rowQuestions(context)
  override def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] =
    parts.checked(issue, choice)
  override def projected: Either[Problems, Vector[PlanMerge.Entry]] = parts.projected
  override def preview: Either[Problems, Vector[PlanMerge.Entry]] = parts.preview
  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    parts.first(context, answers).map(value => PlanRun.Changed(this.modify(_.parts).setTo(value.next), value.merge))
  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    parts.merged(context, answers).flatMap { value =>
      val mapped = value.merge.folds.map(fold => fold.from -> fold.to).toMap
      value.next.runs
        .foldLeft[Either[Problems, (Vector[PlanRun], PlanMerge)]](Right(Vector.empty -> value.merge)) { (done, run) =>
          for
            found <- done
            changed <- run match
              case auxiliary: CataloguePlan.Auxiliary => auxiliary.completed(mapped)
              case other                              => Right(PlanRun.Changed(other, PlanMerge.empty))
          yield (found._1 :+ changed.next) -> found._2.followedBy(changed.merge)
        }
        .map(state => PlanRun.Changed(this.modify(_.parts).setTo(PlanRuns(state._1)), state._2))
    }
  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    parts.localized(mapped, labels).map(value => this.modify(_.parts).setTo(value))
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] =
    parts.relinked(citekeys).map(value => this.modify(_.parts).setTo(value))

object CataloguePlan:
  final case class Sides[A](right: Vector[A], left: Vector[A])
  final case class Row[A](value: A, line: BundlePlan.Line)

  final case class Auxiliary(
      entries: Vector[PlanMerge.Entry],
      override val identities: Set[Id[Record]],
      labels: Map[Kind, Set[PlanRelabels.Label]],
      encoding: Auxiliary.Encoding,
      notices: Vector[PlanQuestions.Text] = Vector.empty,
      references: Auxiliary.References = Auxiliary.References.Raw
  ) extends PlanRun:
    def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
    def foreign: Vector[BundlePlan.Line] = Vector.empty
    def local: Vector[BundlePlan.Line] = Vector.empty
    def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
    def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
    def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    override def projected: Either[Problems, Vector[PlanMerge.Entry]] = Right(entries)
    def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      Right(PlanRun.Changed(this, PlanMerge.empty))
    def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
      Right(PlanRun.Changed(this, PlanMerge.empty))
    def completed(mapped: Map[Id[Record], Id[Record]]): Either[Problems, PlanRun.Changed] = encoding
      .localized(entries, mapped, Auxiliary.References.Complete)
      .map(next =>
        PlanRun.Changed(
          Auxiliary(
            next.entries,
            identities,
            labels,
            encoding,
            (notices ++ next.notes).distinct,
            Auxiliary.References.Complete
          ),
          PlanMerge.empty
            .modify(_.notes)
            .setTo((notices ++ next.notes).distinct)
            .modify(_.omittedAliases)
            .setTo(next.omittedAliases)
        )
      )
    def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)
    def localized(
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, PlanRun] = encoding
      .localized(entries, mapped, references)
      .map(next =>
        Auxiliary(
          next.entries,
          identities,
          this.labels,
          encoding,
          (notices ++ next.notes).distinct,
          Auxiliary.References.Resolved
        )
      )

  object Auxiliary:
    enum References derives CanEqual:
      case Raw, Resolved, Complete
    trait Encoding:
      def localized(
          entries: Vector[PlanMerge.Entry],
          mapped: Map[Id[Record], Id[Record]],
          references: References
      ): Either[Problems, PlanMerge]
