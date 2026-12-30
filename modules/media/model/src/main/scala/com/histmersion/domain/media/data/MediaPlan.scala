package com.histmersion
package domain.media.data

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.{AssetPlan, Name}
import domain.media.links.AssetLinkPlan
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Diff3,
  Kind,
  MergePlanner,
  PairQuestions,
  PlanFolds,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  PlanRun,
  SourcePair
}
import util.data.registry.Contribution
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class MediaPlan(
    figures: MediaPlan.Sides[MediaPlan.Figure],
    links: MediaPlan.Sides[MediaPlan.Link],
    encoding: MediaPlan.Encoding
) extends PlanRun:
  import MediaPlan.*

  def owner: Contribution.Owner = MediaProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = figures.right.map(_.line) ++ links.right.map(_.line)
  def local: Vector[BundlePlan.Line] = figures.left.map(_.line) ++ links.left.map(_.line)
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map.empty
  def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)

  private def label(context: PairQuestions): Name = Text.label(context.input.manifest.instance)

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
    for
      assets <- traverse(figures.right) { row =>
        if uid(row.value.uid) == row.value.uid && uid(row.value.source) == row.value.source then Right(row)
        else encoding.figure(row, row.value.modify(_.uid).using(uid).modify(_.source).using(uid))
      }
      linked <- traverse(links.right) { row =>
        val (target, moved) = row.value.target match
          case AssetLinkPlan.Target.Referable(value) =>
            AssetLinkPlan.Target.Referable(uid(value)) -> (uid(value) != value)
          case value @ AssetLinkPlan.Target.Label(_) => value -> false
        val value = row.value.modify(_.uid).using(uid).modify(_.asset).using(uid).modify(_.target).setTo(target)
        val unchanged = !moved && uid(row.value.uid) == row.value.uid && uid(row.value.asset) == row.value.asset &&
          row.line.source.forall(source => uid(source) == source)
        if unchanged && labels.isEmpty then Right(row)
        else encoding.link(row, value, labels).map(_.modify(_.line.source).using(_.map(uid)))
      }
    yield this.modify(_.figures.right).setTo(assets).modify(_.links.right).setTo(linked)

  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val pairs = context.pairs
      .filter(pair => pair.gate.forall(gate => answers.decision(gate).exists(_.kind == PlanQuestions.Alternative.Map)))
      .map { pair =>
        val incoming = pair.leftBody.isEmpty && pair.rightBody.nonEmpty || context.drafts.exists(issue =>
          issue.kind == PlanQuestions.Kind.BodyDiffers && issue.right.exists(_.uid == pair.right) && answers
            .decision(issue.id)
            .exists(_.kind == PlanQuestions.Alternative.KeepRight)
        )
        AssetPlan.Pair(
          local = pair.left,
          incoming = pair.right,
          if incoming then AssetPlan.Body.Incoming else AssetPlan.Body.Local
        )
      }
    val paired = pairs.map(_.incoming).toSet
    val planned = AssetPlan.reconcile(
      local = figures.left.map(_.value),
      incoming = figures.right.filter(row => paired(row.value.source)).map(_.value),
      pairs,
      label(context)
    )
    val linked = AssetLinkPlan.reconcile(
      local = links.left.map(_.value),
      incoming = links.right.map(_.value),
      planned.folded ++ pairs.map(pair => pair.incoming -> pair.local)
    )
    val owned = foreign.map(_.foreign).toSet
    val folds = linked.folded.toVector
      .filter((from, _) => owned(from))
      .sortWith((a, b) => a._1.precedes(b._1))
      .map((from, to) => PlanFolds.Fold(from = from, to = to))
    for
      assets <- traverse(figures.right) { row =>
        planned.folded.get(row.value.uid).flatMap(uid => figures.left.find(_.value.uid == uid)) match
          case Some(left) =>
            Right(
              left.modify(_.line.foreign).setTo(row.line.foreign).modify(_.line.foreignRev).setTo(row.line.foreignRev)
            )
          case None =>
            val name = planned.renamed.find(_.uid == row.value.uid).fold(row.value.name)(_.name)
            encoding.figure(row, row.value.modify(_.name).setTo(name))
      }
      nextLinks = links.right.map(row =>
        linked.folded
          .get(row.value.uid)
          .flatMap(uid => links.left.find(_.value.uid == uid))
          .fold(row)(left =>
            left.modify(_.line.foreign).setTo(row.line.foreign).modify(_.line.foreignRev).setTo(row.line.foreignRev)
          )
      )
      next = this.modify(_.figures.right).setTo(assets).modify(_.links.right).setTo(nextLinks)
      effects = PlanMerge.Effects.empty
        .modify(_.bodyRenames)
        .setTo(
          planned.bodies.groupMap(_.source)(value =>
            PlanMerge.BodyRename(
              from = PlanRelabels.Label.lift.carried(value.from),
              to = PlanRelabels.Label.lift.carried(value.to)
            )
          )
        )
        .modify(_.tally)
        .setTo(Vector.fill(planned.folded.size)(PlanMerge.Count.AssetsMerged))
    yield PlanRun.Changed(next, PlanMerge.empty.modify(_.folds).setTo(folds).modify(_.effects).setTo(effects))

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val inserts = figures.right.filter(row =>
      context.rows.exists(value =>
        value.line.foreign == row.line.foreign && value.decision == BundlePlan.Decision.Insert
      )
    )
    val planned = AssetPlan.reconcile(
      local = figures.left.map(_.value),
      incoming = inserts.map(_.value),
      Vector.empty,
      label(context)
    )
    val foldedAssets =
      figures.right.filter(row => row.line.foreign != row.value.uid).map(row => row.value.uid -> row.value.uid).toMap
    val incomingLinks = links.right.filter(row => row.line.foreign == row.value.uid)
    val linked =
      AssetLinkPlan.reconcile(local = links.left.map(_.value), incoming = incomingLinks.map(_.value), foldedAssets)
    val linkUids = incomingLinks.map(_.value.uid).toSet
    val foldedLinks = linked.folded.filter((from, to) => linkUids(from) && from != to)
    for
      assets <- traverse(figures.right) { row =>
        planned.renamed
          .find(_.uid == row.value.uid)
          .fold[Either[Problems, Figure]](Right(row))(rename =>
            encoding.figure(row, row.value.modify(_.name).setTo(rename.name))
          )
      }
      next = this
        .modify(_.figures.right)
        .setTo(assets)
        .modify(_.links.right)
        .setTo(
          links.right.map(row =>
            foldedLinks
              .get(row.value.uid)
              .flatMap(uid => links.left.find(_.value.uid == uid))
              .fold(row)(left =>
                left.modify(_.line.foreign).setTo(row.line.foreign).modify(_.line.foreignRev).setTo(row.line.foreignRev)
              )
          )
        )
      information = planned.renamed.flatMap(rename =>
        figures.right.find(_.value.uid == rename.uid).map(row => Text.renamed(from = row.value.name, to = rename.name))
      )
      bodyRenames = planned.renamed
        .flatMap(rename =>
          figures.right
            .find(_.value.uid == rename.uid)
            .filter(row =>
              context.rows.exists(source =>
                source.line.kind == Kind.Source && source.line.uid == row.value.source && source.decision.effect == BundlePlan.Effect.WriteRow
              )
            )
            .map(row =>
              row.value.source -> PlanMerge.BodyRename(
                from = PlanRelabels.Label.lift.carried(row.value.name),
                to = PlanRelabels.Label.lift.carried(rename.name)
              )
            )
        )
        .groupMap(_._1)(_._2)
      effects = PlanMerge.Effects.empty.modify(_.bodyRenames).setTo(bodyRenames)
    yield PlanRun.Changed(
      next,
      PlanMerge.empty
        .modify(_.information)
        .setTo(information)
        .modify(_.effects)
        .setTo(effects)
        .modify(_.folds)
        .setTo(
          foldedLinks.toVector
            .sortWith((one, other) => one._1.precedes(other._1))
            .map((from, to) => PlanFolds.Fold(from = from, to = to))
        )
    )

object MediaPlan:
  final case class Sides[A](left: Vector[A], right: Vector[A])
  final case class Figure(value: AssetPlan.Figure, line: BundlePlan.Line)
  final case class Link(value: AssetLinkPlan.Link, line: BundlePlan.Line)
  trait Encoding:
    def figure(row: Figure, value: AssetPlan.Figure): Either[Problems, Figure]
    def link(row: Link, value: AssetLinkPlan.Link, labels: Map[Id[Record], PlanRelabels.Label]): Either[Problems, Link]

  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    @tailrec def loop(rest: List[A], done: List[B]): Either[Problems, Vector[B]] = rest match
      case Nil           => Right(done.reverse.toVector)
      case value :: tail =>
        read(value) match
          case Left(problems) => Left(problems)
          case Right(next)    => loop(tail, next :: done)
    loop(values.toList, Nil)

  private object Text extends Newtype[String, Pure]:
    def label(instance: Bundle.Instance): Name = Name.sanitized(
      Name.lift.carried(
        carry(
          instance.label
            .map(value => unwrap(lift.carried(value)).trim)
            .filter(_.nonEmpty)
            .getOrElse(instance.id.toString.take(8))
        )
      )
    )
    def renamed(from: Name, to: Name): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"asset ${unwrap(lift.carried(from))}: that name is another figure's in its source here — the bundle's arrives as ${unwrap(lift.carried(to))}"
      )
    )
