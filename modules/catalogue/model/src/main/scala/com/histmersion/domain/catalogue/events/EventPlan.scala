package com.histmersion
package domain.catalogue.events

import domain.catalogue.data.{CataloguePlan, CatalogueProtocol}
import domain.catalogue.places.{Place, PlacePlan}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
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
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final case class EventPlan(
    events: CataloguePlan.Sides[EventPlan.Row],
    across: Set[(Id[Record], Id[Record])],
    encoding: EventPlan.Encoding,
    stage: EventPlan.Stage = EventPlan.Stage.Raw
) extends PlanRun:
  import BundlePlan.Decision
  import EventPlan.*
  import PlanQuestions.Alternative as Alt

  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = events.right.map(_.line)
  def local: Vector[BundlePlan.Line] = events.left.map(_.line)
  override def identities: Set[Id[Record]] = events.right.flatMap(_.references).toSet
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(
    Kind.Event -> (events.left ++ events.right).map(_.line.label).toSet
  )
  def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
    PlanRun.Changed(this, PlanMerge.empty)
  )
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)

  private def same(left: Row, right: Row): Boolean = left.value.event.timeSpan == right.value.event.timeSpan &&
    left.shape == right.shape && left.value.event.placeId == right.value.event.placeId
  private def writable(context: PairQuestions, right: Row): Boolean = context.rows.exists(row =>
    row.line.foreign == right.line.foreign && (row.decision == Decision.Insert || row.decision == Decision.FastForward)
  )
  private def collision(context: PairQuestions, right: Row): Option[Row] = Option
    .when(writable(context, right))(
      events.left.find(left =>
        left.value.event.id == right.value.event.id && left.line.uid != right.line.uid && !context.input
          .tombstoned(left.line.uid)
      )
    )
    .flatten
  private def pairs(context: PairQuestions): Vector[Pair] =
    val direct = events.right.flatMap { right =>
      val conflict =
        context.rows.exists(row => row.line.foreign == right.line.foreign && row.decision == Decision.Conflict)
      val left = if conflict then events.left.find(_.line.uid == right.line.uid) else collision(context, right)
      left.filter(left => same(left = left, right = right)).map(left => Pair(right = right, left = left, Pair.How.Same))
    }
    var claimed = Set.empty[Id[Record]]
    val found = Vector.newBuilder[Pair]
    events.right.sortWith((one, other) => one.line.foreign.precedes(other.line.foreign)).foreach { right =>
      if writable(context, right) && !direct
          .exists(_.right.line.foreign == right.line.foreign) && collision(context, right).isEmpty
      then
        events.left
          .filter(left =>
            left.line.uid != right.line.uid && !claimed(left.line.uid) && across(right.line.foreign -> left.line.uid)
          )
          .sortWith((one, other) =>
            if one.line.label == other.line.label then one.line.uid.precedes(other.line.uid)
            else summon[Ordering[PlanRelabels.Label]].lt(one.line.label, other.line.label)
          )
          .headOption
          .foreach { left =>
            claimed += left.line.uid
            found += Pair(right = right, left = left, Pair.How.Across)
          }
    }
    direct ++ found.result()
  private def issueId(right: Row, left: Row): PlanQuestions.Id = PlanQuestions.Id.of(
    PlanQuestions.Kind.LabelTaken,
    Kind.Event,
    right = Vector(right.line.foreign),
    left = Vector(left.line.uid),
    rightRev = right.line.foreignRev,
    leftRev = left.line.rev,
    PlanQuestions.Text("")
  )
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = events.right.flatMap(right =>
    collision(context, right).filterNot(left => same(left = left, right = right)).map { left =>
      PlanQuestions.Issue(
        issueId(right = right, left = left),
        PlanQuestions.Kind.LabelTaken,
        Kind.Event,
        PlanQuestions.Severity.Blocking,
        PlanQuestions.Text("here that event id belongs to a different record"),
        left = Some(PlanQuestions.Side(left.line.uid, right.line.label, Vector.empty)),
        right = Some(PlanQuestions.Side(right.line.foreign, right.line.label, Vector.empty)),
        Vector(
          PlanQuestions.Text("keep-left leaves the bundle's record out (and whatever needs it)"),
          PlanQuestions.Text(
            "keep-right makes them one, the bundle's fields winning; rename-right keeps both, the bundle's under a new id"
          )
        ),
        Vector(Alt.KeepLeft, Alt.KeepRight, Alt.RenameRight),
        None,
        None,
        Some(encoding.detail(left = left, right = right)),
        Set(Alt.KeepLeft)
      )
    }
  )
  override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    val handled = pairs(context).map(_.right.line.foreign).toSet
    super
      .rowQuestions(context)
      .filterNot(_.right.exists(side => handled(side.uid)))
      .map(issue =>
        val detail = for
          right <- issue.right.flatMap(side => events.right.find(_.line.foreign == side.uid))
          left <- issue.left.flatMap(side => events.left.find(_.line.uid == side.uid))
        yield encoding.detail(left = left, right = right)
        issue.modify(_.detail).setTo(detail.orElse(issue.detail))
      )
  override def checked(issue: PlanQuestions.Issue, choice: PlanQuestions.Choice): Option[Either[Problems, Unit]] =
    Option.when(issue.entity == Kind.Event && choice.kind == Alt.RenameRight)(
      Text.checked(choice.argument, (events.left ++ events.right).map(_.line.label).toSet)
    )

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    events.right
      .foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          next <- encoding.localized(row, mapped, labels, stage)
        yield found :+ next
      }
      .map(next =>
        this.modify(_.events).setTo(events.modify(_.right).setTo(next)).modify(_.stage).setTo(Stage.Localized)
      )

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val automatic = pairs(context)
    val manual = events.right.flatMap(right =>
      collision(context, right)
        .filterNot(left => same(left = left, right = right))
        .flatMap(left =>
          Option.when(answers.decision(issueId(right = right, left = left)).exists(_.kind == Alt.KeepRight))(
            Pair(right = right, left = left, Pair.How.Incoming)
          )
        )
    )
    val folded = (automatic ++ manual)
      .foldLeft[Either[Problems, (Vector[Row], PlanMerge)]](Right(events.right -> PlanMerge.empty)) { (done, pair) =>
        val incoming = pair.how == Pair.How.Incoming
        val value = if incoming then pair.left.value.chosen(pair.right.value, EventExchange.Choice.Incoming)
        else pair.left.value.folded(pair.right.value)
        for
          previous <- done
          next <- encoding.event(value, if incoming then pair.right.shape else pair.left.shape, pair.right.line)
          effect = PlanMerge.empty
            .modify(_.requirements)
            .setTo(Vector(PlanMerge.Requirement.Merge(pair.right.line.foreign)))
            .modify(_.folds)
            .setTo(
              Option
                .when(pair.right.line.uid != pair.left.line.uid)(
                  PlanFolds.Fold(from = pair.right.line.foreign, to = pair.left.line.uid)
                )
                .toVector
            )
            .modify(_.replacements)
            .setTo(Vector(next.line))
            .modify(_.effects.touch)
            .setTo(Set(pair.left.line.uid))
            .modify(_.effects.tally)
            .setTo(Vector(PlanMerge.Count.EventsMerged))
            .modify(_.overrides)
            .setTo(
              Option
                .when(pair.right.line.uid == pair.left.line.uid)(
                  pair.right.line.foreign -> (if next.line.rev == pair.left.line.rev then Decision.Unchanged
                                              else Decision.FastForward)
                )
                .toMap
            )
            .modify(_.information)
            .setTo(Option.unless(incoming)(Text.folded(pair)).toVector)
        yield previous._1.map(row => if row.line.foreign == pair.right.line.foreign then next else row) -> previous._2
          .followedBy(effect)
      }
    for
      previous <- folded
      renamed <- previous._1.foldLeft[Either[Problems, (Vector[Row], PlanMerge)]](Right(Vector.empty -> previous._2)) {
        (done, row) =>
          val name = collision(context, row)
            .flatMap(left => answers.decision(issueId(right = row, left = left)))
            .filter(_.kind == Alt.RenameRight)
            .flatMap(_.argument)
          for
            found <- done
            changed <- name.fold[Either[Problems, (Row, PlanMerge)]](Right(row -> PlanMerge.empty)) { label =>
              encoding
                .event(row.value.modify(_.event.id).setTo(Event.Id.lift.carried(label)), row.shape, row.line)
                .map(next =>
                  next -> PlanMerge.empty
                    .modify(_.replacements)
                    .setTo(Vector(next.line))
                    .modify(_.renames)
                    .setTo(
                      Vector(
                        PlanMerge
                          .Rename(row.line.uid, Kind.Event, from = row.line.label, to = label, PlanMerge.Side.Incoming)
                      )
                    )
                )
            }
          yield (found._1 :+ changed._1) -> found._2.followedBy(changed._2)
      }
    yield PlanRun.Changed(this.modify(_.events.right).setTo(renamed._1), renamed._2)

object EventPlan:
  final case class Edge(
      target: Id[Record],
      kind: Event.Edge.Kind,
      citekey: Event.Citekey,
      sourceUid: Option[Id[Record]],
      note: Option[Event.Edge.Note]
  )
  final case class Snapshot(
      event: Event,
      mark: Carried.Mark,
      parentUid: Option[Id[Record]],
      datings: Vector[Event.Dating],
      edges: Vector[Edge],
      participants: Vector[Event.Participant],
      sourceUid: Option[Id[Record]],
      datingSources: Map[Event.Citekey, Option[Id[Record]]],
      participantSources: Map[(Event.Participant.Actor, Event.Participant.Role), Option[Id[Record]]]
  ):
    private[catalogue] def fields: EventExchange.Recorded = EventExchange.Recorded(
      event = event,
      mark = mark,
      parentUid = parentUid,
      datings = datings,
      edges = Vector.empty,
      participants = participants
    )
    def matches(other: Snapshot, geometry: Place.Geometry.Equality): Either[Problems, EventExchange.Match] =
      fields.matches(other.fields, geometry)
    def folded(other: Snapshot): Snapshot =
      fields
        .folded(other.fields)
        .into[Snapshot]
        .withFieldConst(
          _.edges,
          (edges ++ other.edges.filterNot(value =>
            edges.exists(kept => kept.target == value.target && kept.kind == value.kind)
          ))
            .sortBy(value => (value.target.toString, Bundle.Cursor.lift.carried(value.kind)))(using
              Ordering.Tuple2(using Ordering.String, Bundle.Cursor.codepoint)
            )
        )
        .withFieldConst(_.sourceUid, if event.citekey.nonEmpty then sourceUid else other.sourceUid)
        .withFieldConst(_.datingSources, other.datingSources ++ datingSources)
        .withFieldConst(_.participantSources, other.participantSources ++ participantSources)
        .transform
    def chosen(other: Snapshot, choice: EventExchange.Choice): Snapshot = choice match
      case EventExchange.Choice.Local    => this
      case EventExchange.Choice.Incoming =>
        other.modify(_.mark).setTo(mark).modify(_.event.id).setTo(event.id).folded(this)
  final case class Row(
      value: Snapshot,
      shape: Option[PlacePlan.Shape],
      line: BundlePlan.Line,
      references: Set[Id[Record]]
  )
  enum Stage derives CanEqual:
    case Raw, Localized
  final private case class Pair(right: Row, left: Row, how: Pair.How)
  private object Pair:
    enum How derives CanEqual:
      case Same, Across, Incoming
  trait Encoding:
    def event(
        value: Snapshot,
        shape: Option[PlacePlan.Shape],
        template: BundlePlan.Line
    ): Either[Problems, Row]
    def localized(
        value: Row,
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label],
        stage: Stage
    ): Either[Problems, Row]
    def detail(left: Row, right: Row): PlanQuestions.Detail
  enum Refused extends Problem derives CanEqual:
    case Name(value: Option[PlanRelabels.Label])
    case Taken(value: PlanRelabels.Label)
    def outcome: Outcome = Outcome.Conflict
  private object Text extends Newtype[String, Pure]:
    def checked(value: Option[PlanRelabels.Label], taken: Set[PlanRelabels.Label]): Either[Problems, Unit] = value match
      case None => Left(NonEmptyVector.one(Refused.Name(value)))
      case Some(label) if !unwrap(lift.carried(label)).matches("^[a-z0-9][a-z0-9_.-]*$") =>
        Left(NonEmptyVector.one(Refused.Name(value)))
      case Some(label) if taken(label) => Left(NonEmptyVector.one(Refused.Taken(label)))
      case Some(_)                     => Right(())
    def folded(pair: Pair): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(
        if pair.how == Pair.How.Across then
          s"event ${unwrap(lift.carried(pair.left.value.event.id))}: the bundle's ${unwrap(lift.carried(pair.right.value.event.id))} has the same label, dates and place — one event"
        else
          s"event ${unwrap(lift.carried(pair.left.value.event.id))}: the same dating and place on both sides — one event, datings and participants unioned"
      )
    )
