package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.{Event, EventPlan}
import domain.catalogue.evidence.{Attestation, AttestationPlan}
import domain.catalogue.periods.{HistoricalPeriod, PeriodPlan, StoredPeriod}
import domain.catalogue.places.{Place, PlaceExchange, PlacePlan}
import domain.catalogue.stored.exchange.{AttestationLine, CatalogueLine, EventLine, PeriodLine, PlaceLine}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, BundlePlan, Kind, PlanQuestions, PlanRelabels, Span}
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final private[exchange] case class CatalogueEncoding(
    codec: Bundle.Codec,
    eventTemplates: Vector[EventLine],
    placeIds: Map[Place.Id, Place.Id]
) extends PeriodPlan.Encoding,
      PlacePlan.Encoding,
      EventPlan.Encoding,
      AttestationPlan.Encoding:
  import CatalogueEncoding.*

  private val templateIds = eventTemplates.map(row => row.uid -> row.id).toMap

  private def line[A: JsonValueCodec](
      kind: Kind,
      uid: Id[Record],
      label: PlanRelabels.Label,
      value: A,
      source: Option[Id[Record]],
      dependencies: Vector[BundlePlan.Dependency]
  ): Either[Problems, BundlePlan.Line] =
    val definition = CatalogueProtocol.contribution.carried.find(_.record.contains(kind)).get
    for
      payload <- codec.stamped(definition, Text.payload(writeToString(value)), Bundle.File.Lines(1))
      revision <- readFromString[CatalogueLine.Revision](Text.raw(payload)).rev.toRight(invalid(kind))
    yield BundlePlan.Line(
      kind,
      foreign = uid,
      uid = uid,
      label,
      foreignRev = BundlePlan.Rev.lift.carried(revision),
      rev = BundlePlan.Rev.lift.carried(revision),
      BundlePlan.Presence.Live,
      source,
      dependencies,
      payload
    )

  private def retained(next: BundlePlan.Line, template: BundlePlan.Line): BundlePlan.Line = next
    .modify(_.foreign)
    .setTo(template.foreign)
    .modify(_.foreignRev)
    .setTo(template.foreignRev)

  private def read[A: JsonValueCodec](line: BundlePlan.Line): Either[Problems, A] =
    try Right(readFromString[A](Text.raw(line.payload)))
    catch case _: JsonReaderException => Left(invalid(line.kind))

  def period(value: PeriodLine): Either[Problems, PeriodPlan.Row] = for
    model <- value.model(Bundle.File.Lines(1))
    span <- value.period.fold[Either[Problems, Option[Span]]](Right(None))(value =>
      Span.from(start = value.start, end = value.end).map(Some(_))
    )
    row <- line(Kind.Period, value.uid, PlanRelabels.Label.lift.carried(value.id), value, None, Vector.empty)
  yield PeriodPlan.Row(model, span, row)

  def period(value: StoredPeriod, range: Option[Span], template: BundlePlan.Line): Either[Problems, PeriodPlan.Row] =
    for
      previous <- read[PeriodLine](template)
      dto <- PeriodLine.of(value)
      next <- period(
        dto
          .modify(_.period)
          .setTo(range.map(_.into[PeriodLine.Range].transform))
          .modify(_.creator)
          .setTo(previous.creator.map(_ => dto.creator).flatten)
      )
    yield next.modify(_.line).using(line => retained(next = line, template = template))

  def localized(
      value: PeriodPlan.Row,
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label],
      parents: Map[HistoricalPeriod.Id, HistoricalPeriod.Id]
  ): Either[Problems, PeriodPlan.Row] = for
    dto <- read[PeriodLine](value.line)
    uid = mapped.getOrElse(dto.uid, dto.uid)
    id = Option.when(uid != dto.uid)(labels.get(uid)).flatten.map(HistoricalPeriod.Id.lift.carried(_)).getOrElse(dto.id)
    next <- period(
      dto
        .modify(_.uid)
        .setTo(uid)
        .modify(_.id)
        .setTo(id)
        .modify(_.parentId)
        .using(_.map(value => parents.getOrElse(value, value)))
    )
  yield next.modify(_.line).using(line => retained(next = line, template = value.line))

  def place(value: PlaceLine): Either[Problems, PlacePlan.Row] = for
    model <- value.model(Bundle.File.Lines(1))
    row <- line(Kind.Place, value.uid, PlanRelabels.Label.lift.carried(value.id), value, None, Vector.empty)
  yield PlacePlan.Row(model, value.geom.map(PlacePlan.Shape.lift.carried(_)), row)

  def place(
      value: PlaceExchange.Recorded,
      shape: Option[PlacePlan.Shape],
      template: BundlePlan.Line
  ): Either[Problems, PlacePlan.Row] = for
    previous <- read[PlaceLine](template)
    dto <- PlaceLine.of(value)
    next <- place(dto.modify(_.creator).setTo(previous.creator.map(_ => dto.creator).flatten))
  yield next.modify(_.shape).setTo(shape).modify(_.line).using(line => retained(next = line, template = template))

  def localized(
      value: PlacePlan.Row,
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label],
      parents: Map[Place.Id, Place.Id],
      kept: Map[Id[Record], Place.Id]
  ): Either[Problems, PlacePlan.Row] = for
    dto <- read[PlaceLine](value.line)
    uid = mapped.getOrElse(dto.uid, dto.uid)
    id = kept
      .get(dto.uid)
      .orElse(Option.when(uid != dto.uid)(labels.get(uid)).flatten.map(Place.Id.lift.carried(_)))
      .getOrElse(dto.id)
    next <- place(
      dto
        .modify(_.uid)
        .setTo(uid)
        .modify(_.id)
        .setTo(id)
        .modify(_.relations)
        .using(_.map(value => value.modify(_.parentId).using(id => parents.getOrElse(id, id))))
    )
  yield next.modify(_.line).using(line => retained(next = line, template = value.line))

  def event(value: EventLine): Either[Problems, EventPlan.Row] =
    val ids = templateIds.updated(value.uid, value.id)
    for
      model <- value.model(ids, Bundle.File.Lines(1))
      row <- line(
        Kind.Event,
        value.uid,
        PlanRelabels.Label.lift.carried(value.id),
        value,
        None,
        value.parentUid
          .map(uid => BundlePlan.Dependency(owner = value.uid, target = uid, BundlePlan.Requirement.Optional))
          .toVector ++
          value.edges.map(edge =>
            BundlePlan.Dependency(owner = value.uid, target = edge.dstUid, BundlePlan.Requirement.Optional)
          )
      )
    yield EventPlan.Row(
      model,
      value.geom.map(PlacePlan.Shape.lift.carried(_)),
      row,
      (value.sourceUid.toVector ++ value.datings.flatMap(_.sourceUid) ++ value.edges.flatMap(
        _.sourceUid
      ) ++ value.participants.flatMap(_.sourceUid)).toSet
    )

  def event(
      value: EventPlan.Snapshot,
      shape: Option[PlacePlan.Shape],
      template: BundlePlan.Line
  ): Either[Problems, EventPlan.Row] = for
    previous <- read[EventLine](template)
    dto <- EventLine.of(value)
    next <- event(dto.modify(_.creator).setTo(previous.creator.map(_ => dto.creator).flatten))
  yield next.modify(_.shape).setTo(shape).modify(_.line).using(line => retained(next = line, template = template))

  def localized(
      value: EventPlan.Row,
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label],
      stage: EventPlan.Stage
  ): Either[Problems, EventPlan.Row] =
    def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
    for
      dto <- read[EventLine](value.line)
      id = Option
        .when(uid(dto.uid) != dto.uid)(labels.get(uid(dto.uid)))
        .flatten
        .map(Event.Id.lift.carried(_))
        .getOrElse(dto.id)
      next <- event(
        dto
          .modify(_.uid)
          .using(uid)
          .modify(_.id)
          .setTo(id)
          .modify(_.parentUid)
          .using(_.map(uid))
          .modify(_.sourceUid)
          .using(_.map(uid))
          .modify(_.placeId)
          .using(_.map(value => if stage == EventPlan.Stage.Raw then placeIds.getOrElse(value, value) else value))
          .modify(_.datings)
          .using(_.map(_.modify(_.sourceUid).using(_.map(uid))))
          .modify(_.edges)
          .using(_.map(_.modify(_.dstUid).using(uid).modify(_.sourceUid).using(_.map(uid))))
          .modify(_.participants)
          .using(_.map(_.modify(_.sourceUid).using(_.map(uid))))
      )
    yield next.modify(_.line).using(line => retained(next = line, template = value.line))

  def attestation(value: AttestationLine): Either[Problems, AttestationPlan.Row] = for
    kind <- Attestation.TargetType.parse(value.targetType).toRight(invalid(Kind.Attestation))
    row <- line(
      Kind.Attestation,
      value.uid,
      Text.attestation(kind, value.targetId),
      value,
      Some(value.sourceUid),
      Vector(BundlePlan.Dependency(owner = value.uid, target = value.sourceUid, BundlePlan.Requirement.Required))
    )
  yield AttestationPlan.Row(
    row,
    AttestationPlan.Target(kind, value.targetId, value.targetUid),
    value
      .into[AttestationPlan.Position]
      .withFieldRenamed(_.charStart, _.start)
      .withFieldRenamed(_.charEnd, _.end)
      .withFieldRenamed(_.chunkOrd, _.chunk)
      .transform,
    value.origin
  )

  def localized(
      value: AttestationPlan.Row,
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, AttestationPlan.Row] =
    val _ = labels
    def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
    for
      dto <- read[AttestationLine](value.line)
      next <- attestation(
        dto.modify(_.uid).using(uid).modify(_.sourceUid).using(uid).modify(_.targetUid).using(_.map(uid))
      )
    yield next.modify(_.line).using(line => retained(next = line, template = value.line))

  def folded(value: AttestationPlan.Row, template: BundlePlan.Line): Either[Problems, AttestationPlan.Row] =
    Right(value.modify(_.line).using(line => retained(next = line, template = template)))

  def positioned(
      value: AttestationPlan.Row,
      position: AttestationPlan.Position
  ): Either[Problems, AttestationPlan.Row] = for
    dto <- read[AttestationLine](value.line)
    next <- attestation(
      dto
        .modify(_.charStart)
        .setTo(position.start)
        .modify(_.charEnd)
        .setTo(position.end)
        .modify(_.chunkOrd)
        .setTo(position.chunk)
    )
  yield next.modify(_.line).using(line => retained(next = line, template = value.line))

  def detail(left: PlacePlan.Row, right: PlacePlan.Row): PlanQuestions.Detail = PlanQuestions.Detail(
    Text.placeFields(left = left, right = right),
    None,
    Some(
      PlanQuestions.Place(
        leftGeometry = left.value.place.geometry.map(PlanQuestions.Geometry.lift.carried(_)),
        rightGeometry = right.value.place.geometry.map(PlanQuestions.Geometry.lift.carried(_)),
        leftSpan = left.value.period.map(_.into[PlanQuestions.Range].transform),
        rightSpan = right.value.period.map(_.into[PlanQuestions.Range].transform)
      )
    )
  )

  def detail(left: EventPlan.Row, right: EventPlan.Row): PlanQuestions.Detail = PlanQuestions.Detail(
    Text.eventFields(left = left, right = right),
    None,
    Some(
      PlanQuestions.Place(
        leftGeometry = left.value.event.geometry.map(PlanQuestions.Geometry.lift.carried(_)),
        rightGeometry = right.value.event.geometry.map(PlanQuestions.Geometry.lift.carried(_)),
        leftSpan = Text.span(left.value.event),
        rightSpan = Text.span(right.value.event)
      )
    )
  )

object CatalogueEncoding:
  private def invalid(kind: Kind): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(kind.entry, Bundle.File.Lines(1)))

  private object Text extends Newtype[String, Pure]:
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    private def rawKey[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def text(value: String): PlanQuestions.Text = PlanQuestions.Text.lift.carried(carry(value))
    def attestation(kind: Attestation.TargetType, id: Attestation.TargetId): PlanRelabels.Label =
      PlanRelabels.Label.lift.carried(carry(s"${rawKey(kind.wire)} ${rawKey(id)}"))
    private def clip(value: Option[Event.Description]): Option[PlanQuestions.Text] = value
      .map(value => rawKey(value).trim)
      .filter(_.nonEmpty)
      .map(value => text(if value.length <= 600 then value else value.take(599) + "…"))
    private def period(value: Option[Place.Period]): PlanQuestions.Text = text(value match
      case None                                                    => "none"
      case Some(value) if value.start.isEmpty && value.end.isEmpty => "always"
      case Some(value) => s"${value.start.fold("…")(_.toString)}..${value.end.fold("…")(_.toString)}")
    private def names(values: Vector[Place.Name]): Option[PlanQuestions.Text] =
      Option.when(values.nonEmpty)(text(values.map(value => rawKey(value.name)).mkString("; ")))
    def placeFields(left: PlacePlan.Row, right: PlacePlan.Row): Vector[PlanQuestions.Field] = Vector(
      PlanQuestions.Field(
        PlanQuestions.Text("label"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.place.label)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.place.label))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("kind"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.place.kind)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.place.kind))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("span"),
        left = Some(period(left.value.period)),
        right = Some(period(right.value.period))
      ),
      PlanQuestions.Field(PlanQuestions.Text("names"), left = names(left.value.names), right = names(right.value.names))
    )
    private def dates(value: Event): PlanQuestions.Text = text(
      Vector(value.timeSpan.notBefore, value.timeSpan.beginBy, value.timeSpan.endFrom, value.timeSpan.notAfter)
        .map(_.fold("…")(_.toString))
        .mkString(" · ")
    )
    def span(value: Event): Option[PlanQuestions.Range] =
      val start = value.timeSpan.notBefore.orElse(value.timeSpan.beginBy)
      val end = value.timeSpan.notAfter.orElse(value.timeSpan.endFrom)
      Option.when(start.nonEmpty || end.nonEmpty)(PlanQuestions.Range(start = start, end = end))
    def eventFields(left: EventPlan.Row, right: EventPlan.Row): Vector[PlanQuestions.Field] = Vector(
      PlanQuestions.Field(
        PlanQuestions.Text("id"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.event.id)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.event.id))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("label"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.event.label)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.event.label))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("kind"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.event.kind)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.event.kind))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("dates (not before · begin by · end from · not after)"),
        left = Some(dates(left.value.event)),
        right = Some(dates(right.value.event))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("place"),
        left = left.value.event.placeId.map(PlanQuestions.Text.lift.carried(_)),
        right = right.value.event.placeId.map(PlanQuestions.Text.lift.carried(_))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("historicity"),
        left = Some(PlanQuestions.Text.lift.carried(left.value.event.historicity)),
        right = Some(PlanQuestions.Text.lift.carried(right.value.event.historicity))
      ),
      PlanQuestions.Field(
        PlanQuestions.Text("description"),
        left = clip(left.value.event.description),
        right = clip(right.value.event.description)
      )
    )
