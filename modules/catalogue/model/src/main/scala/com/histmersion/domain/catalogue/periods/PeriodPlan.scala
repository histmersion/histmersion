package com.histmersion
package domain.catalogue.periods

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
  SourcePair,
  Span
}
import util.data.registry.Contribution
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class PeriodPlan(
    periods: CataloguePlan.Sides[PeriodPlan.Row],
    matchesById: Map[Id[Record], HistoricalPeriod.Id],
    encoding: PeriodPlan.Encoding,
    references: PeriodPlan.References = PeriodPlan.References.Raw,
    foldedInformation: Vector[PlanQuestions.Text] = Vector.empty
) extends PlanRun:
  import BundlePlan.Decision
  import PeriodPlan.*
  import PlanQuestions.Alternative as Alt

  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = periods.right.map(_.line)
  def local: Vector[BundlePlan.Line] = periods.left.map(_.line)
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(
    Kind.Period -> (periods.left ++ periods.right).map(_.line.label).toSet
  )
  def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)
  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
    PlanRun.Changed(this, PlanMerge.empty.modify(_.information).setTo(foldedInformation))
  )

  private def pairs(context: PairQuestions): Vector[(Row, Row)] = periods.right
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
      periods.left
        .find(left => left.value.period.id == right.value.period.id && left.line.uid != right.line.uid)
        .orElse(matchesById.get(right.line.foreign).flatMap(id => periods.left.find(_.value.period.id == id)))
        .filter(_.line.uid != right.line.uid)
        .map(right -> _)
    )
  private def same(left: Row, right: Row): Boolean = left.range == right.range &&
    left.value.period.equivalent(right.value.period) == HistoricalPeriod.Match.Same
  private def issueId(right: Row, left: Row): PlanQuestions.Id = PlanQuestions.Id.of(
    PlanQuestions.Kind.NamedPeriodDiffers,
    Kind.Period,
    right = Vector(right.line.foreign),
    left = Vector(left.line.uid),
    rightRev = right.line.foreignRev,
    leftRev = left.line.rev,
    PlanQuestions.Text("")
  )
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = pairs(context).collect {
    case (right, left) if left.value.period.id == right.value.period.id && !same(left = left, right = right) =>
      PlanQuestions.Issue(
        issueId(right = right, left = left),
        PlanQuestions.Kind.NamedPeriodDiffers,
        Kind.Period,
        PlanQuestions.Severity.Blocking,
        Text.title(left = left, right = right),
        left = Some(
          PlanQuestions
            .Side(left.line.uid, left.line.label, Vector(PlanQuestions.Text.lift.carried(left.value.period.label)))
        ),
        right = Some(
          PlanQuestions.Side(
            right.line.foreign,
            right.line.label,
            Vector(PlanQuestions.Text.lift.carried(right.value.period.label))
          )
        ),
        Vector(
          PlanQuestions.Text("keep-left keeps this collection's period; keep-right takes the bundle's label and span")
        ),
        Vector(Alt.KeepLeft, Alt.KeepRight),
        None,
        None,
        Some(
          PlanQuestions.Detail(
            Text.fields(left = left, right = right),
            None,
            Some(
              PlanQuestions.Place(
                leftGeometry = None,
                rightGeometry = None,
                leftSpan = left.range.map(value => PlanQuestions.Range(start = value.start, end = value.end)),
                rightSpan = right.range.map(value => PlanQuestions.Range(start = value.start, end = value.end))
              )
            )
          )
        ),
        Set.empty
      )
  }

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    val ids = if references == References.Resolved then Map.empty[HistoricalPeriod.Id, HistoricalPeriod.Id]
    else
      periods.right
        .flatMap(right =>
          matchesById.get(right.line.foreign).filter(_ != right.value.period.id).map(right.value.period.id -> _)
        )
        .toMap
    periods.right
      .foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          next <- encoding.localized(row, mapped, labels, ids)
        yield found :+ next
      }
      .map(next => this.modify(_.periods.right).setTo(next).modify(_.references).setTo(References.Resolved))

  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    pairs(context)
      .foldLeft[Either[Problems, (Vector[Row], PlanMerge)]](Right(periods.right -> PlanMerge.empty)) { (done, pair) =>
        val (right, left) = pair
        val automatic = left.value.period.id != right.value.period.id || same(left = left, right = right)
        val choice = answers.decision(issueId(right = right, left = left)).map(_.kind)
        if !automatic && choice.isEmpty then done
        else
          for
            previous <- done
            keep = !automatic && choice.contains(Alt.KeepLeft)
            incoming = !automatic && choice.contains(Alt.KeepRight)
            value = if incoming then left.value.folded(right.value, StoredPeriod.Choice.Right) else left.value
            next <-
              if keep then Right(right)
              else encoding.period(value, if incoming then right.range else left.range, right.line)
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
              .setTo(Vector(PlanMerge.Count.PeriodsMerged))
              .modify(_.overrides)
              .setTo(
                Option.when(!automatic && choice.contains(Alt.KeepLeft))(right.line.foreign -> Decision.Kept).toMap
              )
              .modify(_.information)
              .setTo(
                Option.when(automatic)(Text.folded(left = left.value.period.id, right = right.value.period.id)).toVector
              )
          yield previous._1.map(row => if row.line.foreign == right.line.foreign then next else row) -> previous._2
            .followedBy(effect)
      }
      .map(state =>
        PlanRun.Changed(
          this
            .modify(_.periods)
            .setTo(periods.modify(_.right).setTo(state._1))
            .modify(_.foldedInformation)
            .setTo(state._2.information),
          state._2.modify(_.information).setTo(Vector.empty)
        )
      )

object PeriodPlan:
  enum References derives CanEqual:
    case Raw, Resolved
  final case class Row(value: StoredPeriod, range: Option[Span], line: BundlePlan.Line)
  trait Encoding:
    def period(value: StoredPeriod, range: Option[Span], template: BundlePlan.Line): Either[Problems, Row]
    def localized(
        value: Row,
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label],
        parents: Map[HistoricalPeriod.Id, HistoricalPeriod.Id]
    ): Either[Problems, Row]
  private object Text extends Newtype[String, Pure]:
    private def raw[T, C](value: T)(using Newtype.Lift[T, String, C]): String = unwrap(lift.carried(value))
    private def span(value: Option[Span]): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry(value match
      case None                                                    => "none"
      case Some(value) if value.start.isEmpty && value.end.isEmpty => "always"
      case Some(value) => s"${value.start.fold("…")(_.toString)}..${value.end.fold("…")(_.toString)}"))
    def title(left: Row, right: Row): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        s"named period ${raw(right.value.period.id)} was added on both sides and says something else: ${raw(left.value.period.label)} ${raw(span(left.range))} here, ${raw(right.value.period.label)} ${raw(span(right.range))} in the bundle"
      )
    )
    def fields(left: Row, right: Row): Vector[PlanQuestions.Field] = Vector(
      PlanQuestions.Field(
        PlanQuestions.Text("label"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.period.label)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.period.label))
      ),
      PlanQuestions.Field(PlanQuestions.Text("span"), left = Some(span(left.range)), right = Some(span(right.range))),
      PlanQuestions.Field(
        PlanQuestions.Text("authority"),
        left = left.value.period.authority.map(PlanQuestions.Text.lift.carried(_)),
        right = right.value.period.authority.map(PlanQuestions.Text.lift.carried(_))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("region"),
        left = left.value.period.region.map(PlanQuestions.Text.lift.carried(_)),
        right = right.value.period.region.map(PlanQuestions.Text.lift.carried(_))
      )
    )
    def folded(left: HistoricalPeriod.Id, right: HistoricalPeriod.Id): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(s"named period ${raw(left)}: the bundle's ${raw(right)} is the same period — this collection's kept")
      )
