package com.histmersion
package domain.catalogue.places

import domain.catalogue.data.{CataloguePlan, CatalogueProtocol}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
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

final case class PlacePlan(
    places: CataloguePlan.Sides[PlacePlan.Row],
    matchesById: Map[Id[Record], Place.Id],
    encoding: PlacePlan.Encoding,
    raw: Vector[PlacePlan.Row],
    stage: PlacePlan.Stage = PlacePlan.Stage.Raw,
    renamed: Vector[PlacePlan.Renamed] = Vector.empty,
    foldedInformation: Vector[PlanQuestions.Text] = Vector.empty
) extends PlanRun:
  import BundlePlan.Decision
  import PlacePlan.*
  import PlanQuestions.Alternative as Alt

  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = places.right.map(_.line)
  def local: Vector[BundlePlan.Line] = places.left.map(_.line)
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(Kind.Place -> (places.left ++ raw).map(_.line.label).toSet)
  def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)
  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
    PlanRun.Changed(this, PlanMerge.empty.modify(_.information).setTo(foldedInformation))
  )

  private def pairs(context: PairQuestions): Vector[(Row, Row)] = places.right
    .filter(right =>
      context.rows.exists(row =>
        row.line.foreign == right.line.foreign &&
          (row.decision == Decision.Insert || row.decision == Decision.FastForward)
      )
    )
    .sortWith((one, other) =>
      if one.line.label == other.line.label then one.line.foreign.precedes(other.line.foreign)
      else summon[Ordering[PlanRelabels.Label]].lt(one.line.label, other.line.label)
    )
    .flatMap(right =>
      places.left
        .find(left => left.value.place.id == right.value.place.id && left.line.uid != right.line.uid)
        .orElse(matchesById.get(right.line.foreign).flatMap(id => places.left.find(_.value.place.id == id)))
        .filter(_.line.uid != right.line.uid)
        .map(right -> _)
    )
  private def same(left: Row, right: Row): Boolean =
    left.shape == right.shape && left.value.period == right.value.period
  private def issueId(right: Row, left: Row): PlanQuestions.Id = PlanQuestions.Id.of(
    PlanQuestions.Kind.PlaceDiffers,
    Kind.Place,
    right = Vector(right.line.foreign),
    left = Vector(left.line.uid),
    rightRev = right.line.foreignRev,
    leftRev = left.line.rev,
    PlanQuestions.Text("")
  )
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = pairs(context).collect {
    case (right, left) if left.value.place.id == right.value.place.id && !same(left = left, right = right) =>
      PlanQuestions.Issue(
        issueId(right = right, left = left),
        PlanQuestions.Kind.PlaceDiffers,
        Kind.Place,
        PlanQuestions.Severity.Blocking,
        Text.title(right.value.place.id, if left.shape == right.shape then Difference.Time else Difference.Geometry),
        left = Some(
          PlanQuestions
            .Side(left.line.uid, left.line.label, Vector(PlanQuestions.Text.lift.carried(left.value.place.label)))
        ),
        right = Some(
          PlanQuestions.Side(
            right.line.foreign,
            right.line.label,
            Vector(PlanQuestions.Text.lift.carried(right.value.place.label))
          )
        ),
        Vector(
          PlanQuestions.Text(
            "keep-left keeps this collection's place (the bundle's events point at it); keep-right takes the bundle's geometry and span"
          )
        ),
        Vector(Alt.KeepLeft, Alt.KeepRight),
        None,
        None,
        Some(encoding.detail(left = left, right = right)),
        Set.empty
      )
  }
  override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = super
    .rowQuestions(context)
    .map(issue =>
      val detail = for
        right <- issue.right.flatMap(side => places.right.find(_.line.foreign == side.uid))
        left <- issue.left.flatMap(side => places.left.find(_.line.uid == side.uid))
      yield encoding.detail(left = left, right = right)
      issue.modify(_.detail).setTo(detail.orElse(issue.detail))
    )

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    val notices = if stage == Stage.Localized then renamed
    else
      raw
        .filterNot(row => mapped.contains(row.line.foreign))
        .flatMap(right =>
          places.left.find(_.line.uid == right.line.foreign).filter(_.value.place.id != right.value.place.id).map {
            left =>
              Renamed(
                right.line.foreign,
                from = right.value.place.id,
                to = left.value.place.id,
                if places.left
                    .exists(row => row.value.place.id == right.value.place.id && row.line.uid != right.line.foreign)
                then Renamed.Fate.Kept
                else Renamed.Fate.Followed
              )
          }
        )
    val references = if stage == Stage.Localized then Map.empty[Place.Id, Place.Id]
    else
      raw
        .flatMap(right =>
          matchesById.get(right.line.foreign).filter(_ != right.value.place.id).map(right.value.place.id -> _)
        )
        .toMap ++
        notices.filter(_.fate == Renamed.Fate.Kept).map(value => value.from -> value.to)
    val kept = if stage == Stage.Localized then Map.empty[Id[Record], Place.Id]
    else notices.filter(_.fate == Renamed.Fate.Kept).map(value => value.uid -> value.to).toMap
    places.right
      .foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          next <- encoding.localized(row, mapped, labels, references, kept)
        yield found :+ next
      }
      .map(next =>
        this
          .modify(_.places)
          .setTo(places.modify(_.right).setTo(next))
          .modify(_.stage)
          .setTo(Stage.Localized)
          .modify(_.renamed)
          .setTo(notices)
      )

  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val initial = PlanMerge.empty
    pairs(context)
      .foldLeft[Either[Problems, (Vector[Row], PlanMerge)]](Right(places.right -> initial)) { (done, pair) =>
        val (right, left) = pair
        val automatic = left.value.place.id != right.value.place.id || same(left = left, right = right)
        val choice = answers.decision(issueId(right = right, left = left)).map(_.kind)
        if !automatic && choice.isEmpty then done
        else
          for
            previous <- done
            keep = !automatic && choice.contains(Alt.KeepLeft)
            incoming = !automatic && choice.contains(Alt.KeepRight)
            value =
              if incoming then left.value.chosen(right.value, PlaceExchange.Choice.Incoming)
              else left.value.folded(right.value)
            next <-
              if keep then Right(right)
              else encoding.place(value, if incoming then right.shape else left.shape, right.line)
            effect = PlanMerge.empty
              .modify(_.requirements)
              .setTo(Vector(PlanMerge.Requirement.Merge(right.line.foreign)))
              .modify(_.folds)
              .setTo(Vector(PlanFolds.Fold(from = right.line.foreign, to = left.line.uid)))
              .modify(_.replacements)
              .setTo(Option.unless(keep)(next.line).toVector)
              .modify(_.effects.touch)
              .setTo(Set(left.line.uid))
              .modify(_.effects.tally)
              .setTo(Vector(PlanMerge.Count.PlacesMerged))
              .modify(_.overrides)
              .setTo(Option.when(keep)(right.line.foreign -> Decision.Kept).toMap)
              .modify(_.information)
              .setTo(
                Option.when(automatic)(Text.folded(left = left.value.place.id, right = right.value.place.id)).toVector
              )
          yield previous._1.map(row => if row.line.foreign == right.line.foreign then next else row) -> previous._2
            .followedBy(effect)
      }
      .map(state =>
        PlanRun.Changed(
          this
            .modify(_.places)
            .setTo(places.modify(_.right).setTo(state._1))
            .modify(_.foldedInformation)
            .setTo(state._2.information),
          state._2.modify(_.information).setTo(renamed.map(Text.renamed))
        )
      )

object PlacePlan:
  final case class Row(value: PlaceExchange.Recorded, shape: Option[Shape], line: BundlePlan.Line)
  type Shape = Shape.T
  object Shape extends Newtype[String, Pure]
  enum Stage derives CanEqual:
    case Raw, Localized
  enum Difference derives CanEqual:
    case Time, Geometry
  final case class Renamed(uid: Id[Record], from: Place.Id, to: Place.Id, fate: Renamed.Fate)
  object Renamed:
    enum Fate derives CanEqual:
      case Kept, Followed
  trait Encoding:
    def place(value: PlaceExchange.Recorded, shape: Option[Shape], template: BundlePlan.Line): Either[Problems, Row]
    def localized(
        value: Row,
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label],
        parents: Map[Place.Id, Place.Id],
        kept: Map[Id[Record], Place.Id]
    ): Either[Problems, Row]
    def detail(left: Row, right: Row): PlanQuestions.Detail
  private object Text extends Newtype[String, Pure]:
    def title(id: Place.Id, difference: Difference): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"place ${unwrap(lift.carried(id))} was added on both sides, with different ${
          if difference == Difference.Geometry then "geometries" else "time spans"
        }")
    )
    def folded(left: Place.Id, right: Place.Id): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"place ${unwrap(lift.carried(left))}: the bundle's ${unwrap(lift.carried(right))} is the same place — one place, names unioned"
      )
    )
    def renamed(value: Renamed): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"place ${unwrap(lift.carried(value.to))}: renamed ${unwrap(lift.carried(value.from))} in the bundle" +
          (if value.fate == Renamed.Fate.Kept then
             s", but here ${unwrap(lift.carried(value.from))} is another place — it keeps its id"
           else " — renamed here too (the old id stays an alias)")
      )
    )
