package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.Newtype
import util.identity.{Record, Referable as IdentityReferable, Reference}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.math.hypot

final case class Event(
    id: Event.Id,
    label: Event.Label,
    kind: Event.Kind,
    timeSpan: Event.TimeSpan,
    historicity: Event.Historicity,
    placeId: Option[Place.Id],
    parentId: Option[Event.Id],
    description: Option[Event.Description],
    citekey: Option[Event.Citekey],
    scale: Event.Scale,
    scaleStated: Event.ScaleStated,
    tier: Event.Tier,
    precision: Event.Precision,
    central: Option[Event.Central],
    plusMinus: Option[Event.PlusMinus],
    datingMethod: Option[Event.DatingMethod],
    names: Vector[Event.Names],
    catalogue: Option[Event.Catalogue],
    wikidata: Option[Event.Wikidata],
    geometry: Option[Event.Geometry],
    creator: Option[Creator],
    createdAt: Option[Event.CreatedAt]
)

object Event:
  private[catalogue] def jsonString(raw: String): String =
    "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

  type RawYear = RawYear.T
  object RawYear extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): RawYear = carry(raw)

  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Id = carry(raw)
    private[catalogue] def rawOf(value: Id): String = unwrap(value)
    private[catalogue] def option(raw: String): Option[Id] =
      val trimmed = raw.trim
      if trimmed.isEmpty then None else Some(carry(trimmed))

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Label = carry(raw)
    private[catalogue] def rawOf(value: Label): String = unwrap(value)

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Kind = carry(raw)
    private[catalogue] def rawOf(value: Kind): String = unwrap(value)

  type Historicity = Historicity.T
  object Historicity extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Historicity = carry(raw)
    private[catalogue] def rawOf(value: Historicity): String = unwrap(value)
    val Attested: Historicity = carry("attested")
    val Legendary: Historicity = carry("legendary")

  type Description = Description.T
  object Description extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Description = carry(raw)
    private[catalogue] def rawOf(value: Description): String = unwrap(value)

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Citekey = carry(raw)
    private[catalogue] def rawOf(value: Citekey): String = unwrap(value)

  type Scale = Scale.T
  object Scale extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Scale = carry(raw)
    private[catalogue] def rawOf(value: Scale): String = unwrap(value)
    val Local: Scale = carry("local")
    val Regional: Scale = carry("regional")

  enum ScaleStated derives CanEqual:
    case Stated, Inferred

  type Tier = Tier.T
  object Tier extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Tier = carry(raw)
    private[catalogue] def rawOf(value: Tier): String = unwrap(value)
    val Attested: Tier = carry("attested")
    val Catalogue: Tier = carry("catalogue")

  type Precision = Precision.T
  object Precision extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Precision = carry(raw)
    private[catalogue] def rawOf(value: Precision): String = unwrap(value)
    val Precise: Precision = carry("precise")
    val Approximate: Precision = carry("approximate")
    val Imprecise: Precision = carry("imprecise")
    val Undated: Precision = carry("undated")

  type Central = Central.T
  object Central extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Central = carry(raw)
    private[catalogue] def rawOf(value: Central): Long = unwrap(value)

    private[catalogue] def yearText(value: Central): String =
      val year = unwrap(value)
      if year < 0 then s"${-year} BCE" else if year == 0 then "1 BCE" else s"$year CE"

  type PlusMinus = PlusMinus.T
  object PlusMinus extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): PlusMinus = carry(raw)
    private[catalogue] def rawOf(value: PlusMinus): Long = unwrap(value)

  type DatingMethod = DatingMethod.T
  object DatingMethod extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): DatingMethod = carry(raw)
    private[catalogue] def rawOf(value: DatingMethod): String = unwrap(value)

  type Names = Names.T
  object Names extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Names = carry(raw)
    private[catalogue] def rawOf(value: Names): String = unwrap(value)

  type Catalogue = Catalogue.T
  object Catalogue extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Catalogue = carry(raw)
    private[catalogue] def rawOf(value: Catalogue): String = unwrap(value)

  type Wikidata = Wikidata.T
  object Wikidata extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Wikidata = carry(raw)
    private[catalogue] def rawOf(value: Wikidata): String = unwrap(value)

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Geometry = carry(raw)
    private[catalogue] def rawOf(value: Geometry): String = unwrap(value)

    trait Codec:
      def parse(document: Geometry): Either[Problems, Shape]
      def outline(document: Geometry, tolerance: EventService.GeoTolerance): Either[Problems, Geo.Outline]

    final case class Shape(
        kind: Shape.Kind,
        points: Vector[Place.Point] = Vector.empty,
        lines: Vector[Vector[Place.Point]] = Vector.empty,
        areas: Vector[Vector[Vector[Place.Point]]] = Vector.empty
    ):
      private def vertices: Vector[Place.Point] = points ++ lines.flatten ++ areas.flatten.flatten

      private[events] def hasOutline: Boolean = kind == Shape.Kind.Polygon || kind == Shape.Kind.MultiPolygon

      private[events] def overlaps(area: Query.Area): Boolean =
        val all = vertices
        all.nonEmpty &&
        all.map(point => Place.Lon.rawOf(point.lon)).min <= Place.Lon.rawOf(area.maxLon) &&
        all.map(point => Place.Lon.rawOf(point.lon)).max >= Place.Lon.rawOf(area.minLon) &&
        all.map(point => Place.Lat.rawOf(point.lat)).min <= Place.Lat.rawOf(area.maxLat) &&
        all.map(point => Place.Lat.rawOf(point.lat)).max >= Place.Lat.rawOf(area.minLat)

      private[events] def anchor: Option[Place.Point] =
        if areas.exists(_.exists(_.nonEmpty)) then areas.flatMap(Shape.interior).maxByOption(_._2).map(_._1)
        else if lines.exists(_.nonEmpty) then Shape.lineAnchor(lines)
        else Shape.nearest(points, Shape.mean(points))

    object Shape:
      enum Kind derives CanEqual:
        case Point, MultiPoint, Line, MultiLine, Polygon, MultiPolygon, Collection

      private def xy(point: Place.Point): (Double, Double) =
        (Place.Lon.rawOf(point.lon), Place.Lat.rawOf(point.lat))

      private def point(x: Double, y: Double): Place.Point =
        Place.Point(lat = Place.Lat.lifted(y), lon = Place.Lon.lifted(x))

      private def mean(points: Vector[Place.Point]): Option[Place.Point] =
        Option.when(points.nonEmpty)(
          point(
            points.map(value => Place.Lon.rawOf(value.lon)).sum / points.size.toDouble,
            points.map(value => Place.Lat.rawOf(value.lat)).sum / points.size.toDouble
          )
        )

      private def nearest(points: Vector[Place.Point], centre: Option[Place.Point]): Option[Place.Point] =
        centre.flatMap { middle =>
          val (x, y) = xy(middle)
          points.minByOption { candidate =>
            val (a, b) = xy(candidate)
            hypot(a - x, b - y)
          }
        }

      private def lineAnchor(lines: Vector[Vector[Place.Point]]): Option[Place.Point] =
        val segments = lines.flatMap(
          _.sliding(2)
            .collect { case Vector(a, b) =>
              val (ax, ay) = xy(a)
              val (bx, by) = xy(b)
              val length = hypot(bx - ax, by - ay)
              (length, (ax + bx) / 2.0, (ay + by) / 2.0)
            }
            .toVector
        )
        val length = segments.map(_._1).sum
        val centre =
          if length == 0.0 then mean(lines.flatten)
          else
            Some(
              point(
                segments.map((weight, x, _) => weight * x).sum / length,
                segments.map((weight, _, y) => weight * y).sum / length
              )
            )
        val interior = lines.flatMap(_.drop(1).dropRight(1))
        nearest(if interior.nonEmpty then interior else lines.flatten, centre)

      private def interior(rings: Vector[Vector[Place.Point]]): Option[(Place.Point, Double)] =
        val all = rings.flatten
        all.headOption.flatMap { first =>
          val ys = all.map(value => Place.Lat.rawOf(value.lat))
          val middle = (ys.min + ys.max) / 2.0
          val low = ys.filter(_ <= middle).maxOption.getOrElse(ys.min)
          val high = ys.filter(_ > middle).minOption.getOrElse(ys.max)
          val y = (low + high) / 2.0
          val crossings = rings
            .flatMap(
              _.sliding(2)
                .flatMap {
                  case Vector(a, b) =>
                    val (ax, ay) = xy(a)
                    val (bx, by) = xy(b)
                    Option.when((ay <= y && by > y) || (by <= y && ay > y))(ax + (y - ay) * (bx - ax) / (by - ay))
                  case _ => None
                }
                .toVector
            )
            .sorted
          crossings
            .grouped(2)
            .collect { case Vector(left, right) =>
              (point((left + right) / 2.0, y), right - left)
            }
            .maxByOption(_._2)
            .orElse(Some((first, 0.0)))
        }

  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): CreatedAt = carry(raw)
    private[catalogue] def rawOf(value: CreatedAt): String = unwrap(value)

  final case class TimeSpan(
      notBefore: Option[Year] = None,
      beginBy: Option[Year] = None,
      endFrom: Option[Year] = None,
      notAfter: Option[Year] = None
  ) derives CanEqual:
    private[events] def startOrder: (Boolean, Option[Year]) =
      val start = notBefore.orElse(beginBy)
      (start.isEmpty, start)

    def outer: Option[(Year, Year)] =
      val start = notBefore.orElse(beginBy).orElse(endFrom).orElse(notAfter)
      val end = notAfter.orElse(endFrom).orElse(beginBy).orElse(notBefore)
      for
        a <- start
        b <- end
        lo <- Year.lift.parsed(RawYear.lifted(math.min(a.rawValue, b.rawValue))).toOption
        hi <- Year.lift.parsed(RawYear.lifted(math.max(a.rawValue, b.rawValue))).toOption
      yield (lo, hi)

  final case class Put(
      label: Event.Label,
      kind: Event.Kind,
      timeSpan: Event.TimeSpan,
      historicity: Event.Historicity,
      geometry: Option[Event.Geometry],
      placeId: Option[Place.Id],
      parentId: Option[Event.Id],
      description: Option[Event.Description],
      citekey: Option[Event.Citekey],
      scale: Option[Event.Scale],
      datings: Vector[Event.Dating],
      edges: Vector[Event.Edge],
      participants: Vector[Event.Participant]
  )

  final case class Patch(
      label: Option[Event.Label],
      kind: Option[Event.Kind],
      timeSpan: Option[Event.TimeSpan],
      historicity: Option[Event.Historicity],
      geometry: Option[Event.Geometry],
      placeId: Option[Place.Id],
      parentId: Option[Event.Id],
      description: Option[Event.Description],
      citekey: Option[Event.Citekey],
      scale: Option[Event.Scale],
      wikidata: Option[Event.Wikidata],
      datings: Option[Vector[Event.Dating]],
      edges: Option[Vector[Event.Edge]],
      participants: Option[Vector[Event.Participant]]
  ):
    def fields: Vector[(Event.Correction.Field, Event.Correction.Value)] =
      Vector(
        label.map(v => "label" -> Event.jsonString(Event.Label.rawOf(v))),
        kind.map(v => "kind" -> Event.jsonString(Event.Kind.rawOf(v))),
        description.map(v => "description" -> Event.jsonString(Event.Description.rawOf(v))),
        citekey.map(v => "citekey" -> Event.jsonString(Event.Citekey.rawOf(v))),
        timeSpan.map(ts =>
          "timeSpan" ->
            (s"""{"notBefore":${ts.notBefore.map(_.rawValue.toString).getOrElse("null")},""" +
              s""""beginBy":${ts.beginBy.map(_.rawValue.toString).getOrElse("null")},""" +
              s""""endFrom":${ts.endFrom.map(_.rawValue.toString).getOrElse("null")},""" +
              s""""notAfter":${ts.notAfter.map(_.rawValue.toString).getOrElse("null")}}""")
        ),
        historicity.map(v => "historicity" -> Event.jsonString(Event.Historicity.rawOf(v))),
        placeId.map(v => "placeId" -> Event.jsonString(Place.Id.rawOf(v))),
        parentId.map(v => "parentId" -> Event.jsonString(Event.Id.rawOf(v))),
        scale.map(v => "scale" -> Event.jsonString(Event.Scale.rawOf(v))),
        wikidata.map(v => "wikidata" -> Event.jsonString(Event.Wikidata.rawOf(v)))
      ).collect { case Some(pair) => (Event.Correction.Field.lifted(pair._1), Event.Correction.Value.lifted(pair._2)) }

  object Patch:
    def fieldsOfPut(in: Event.Put): Vector[(Event.Correction.Field, Event.Correction.Value)] =
      Vector(
        "label" -> Event.jsonString(Event.Label.rawOf(in.label)),
        "kind" -> Event.jsonString(Event.Kind.rawOf(in.kind)),
        "description" -> in.description.map(v => Event.jsonString(Event.Description.rawOf(v))).getOrElse("null"),
        "citekey" -> in.citekey.map(v => Event.jsonString(Event.Citekey.rawOf(v))).getOrElse("null"),
        "historicity" -> Event.jsonString(Event.Historicity.rawOf(in.historicity)),
        "placeId" -> in.placeId.map(v => Event.jsonString(Place.Id.rawOf(v))).getOrElse("null"),
        "parentId" -> in.parentId.map(v => Event.jsonString(Event.Id.rawOf(v))).getOrElse("null"),
        "scale" -> in.scale.map(v => Event.jsonString(Event.Scale.rawOf(v))).getOrElse("null")
      ).map((f, v) => (Event.Correction.Field.lifted(f), Event.Correction.Value.lifted(v)))

  final case class Page(total: Page.Total, events: Vector[Event], offset: Page.Offset, next: Option[Page.Offset])

  object Page:
    type Total = Total.T
    object Total extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Total = carry(raw)
      private[catalogue] def rawOf(value: Total): Int = unwrap(value)

    type Offset = Offset.T
    object Offset extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Offset = carry(raw)
      private[catalogue] def rawOf(value: Offset): Int = unwrap(value)

  final case class Geo(
      event: Event,
      lat: Place.Lat,
      lon: Place.Lon,
      anchor: Geo.Anchor,
      placeLabel: Option[Place.Label],
      outline: Option[Geo.Outline],
      size: Option[Geo.Size],
      dating: Option[Geo.Dating]
  )

  object Geo:
    type Anchor = Anchor.T
    object Anchor extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Anchor = carry(raw)
      private[catalogue] def rawOf(value: Anchor): String = unwrap(value)

    type Outline = Outline.T
    object Outline extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Outline = carry(raw)
      private[catalogue] def rawOf(value: Outline): String = unwrap(value)

    type Size = Size.T
    object Size extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Size = carry(raw)
      private[catalogue] def rawOf(value: Size): String = unwrap(value)

    type Dating = Dating.T
    object Dating extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Dating = carry(raw)
      private[catalogue] def rawOf(value: Dating): String = unwrap(value)

    type Limit = Limit.T
    object Limit extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Limit = carry(raw)
      private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

    final case class List(events: Vector[Geo], unplaced: List.Unplaced, imprecise: List.Imprecise)

    object List:
      type Unplaced = Unplaced.T
      object Unplaced extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Unplaced = carry(raw)
        private[catalogue] def rawOf(value: Unplaced): Int = unwrap(value)

      type Imprecise = Imprecise.T
      object Imprecise extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Imprecise = carry(raw)
        private[catalogue] def rawOf(value: Imprecise): Int = unwrap(value)

  final case class Dating(
      eventId: Event.Id,
      citekey: Event.Citekey,
      timeSpan: Event.TimeSpan,
      method: Option[Dating.Method],
      note: Option[Dating.Note]
  )

  object Dating:
    type Method = Method.T
    object Method extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Method = carry(raw)
      private[catalogue] def rawOf(value: Method): String = unwrap(value)

    type Note = Note.T
    object Note extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Note = carry(raw)
      private[catalogue] def rawOf(value: Note): String = unwrap(value)

  final case class Edge(
      srcId: Event.Id,
      dstId: Event.Id,
      kind: Edge.Kind,
      citekey: Event.Citekey,
      note: Option[Edge.Note]
  )

  object Edge:
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Kind = carry(raw)
      private[catalogue] def rawOf(value: Kind): String = unwrap(value)

    type Note = Note.T
    object Note extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Note = carry(raw)
      private[catalogue] def rawOf(value: Note): String = unwrap(value)

  final case class Participant(
      eventId: Event.Id,
      actor: Participant.Actor,
      role: Participant.Role,
      citekey: Option[Event.Citekey]
  )

  object Participant:
    type Actor = Actor.T
    object Actor extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Actor = carry(raw)
      private[catalogue] def rawOf(value: Actor): String = unwrap(value)

    type Role = Role.T
    object Role extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Role = carry(raw)
      private[catalogue] def rawOf(value: Role): String = unwrap(value)

  final case class SourceRef(
      citekey: Event.Citekey,
      title: Option[SourceRef.Title],
      year: Option[Year],
      via: SourceRef.Via,
      quote: Option[SourceRef.Quote]
  )

  object SourceRef:
    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Title = carry(raw)
      private[catalogue] def rawOf(value: Title): String = unwrap(value)

    type Via = Via.T
    object Via extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Via = carry(raw)
      private[catalogue] def rawOf(value: Via): String = unwrap(value)

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Quote = carry(raw)
      private[catalogue] def rawOf(value: Quote): String = unwrap(value)

  final case class FindingRef(
      id: FindingRef.Id,
      citekey: Event.Citekey,
      claim: FindingRef.Claim,
      km: FindingRef.Km,
      yearGap: FindingRef.YearGap,
      periodStart: Option[Year],
      periodEnd: Option[Year]
  )

  object FindingRef:
    final case class Located(
        id: FindingRef.Id,
        citekey: Event.Citekey,
        claim: FindingRef.Claim,
        point: Option[Place.Point],
        period: Place.Period
    )

    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Id = carry(raw)
      private[catalogue] def rawOf(value: Id): String = unwrap(value)

    type Claim = Claim.T
    object Claim extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Claim = carry(raw)
      private[catalogue] def rawOf(value: Claim): String = unwrap(value)

    type Km = Km.T
    object Km extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Km = carry(raw)
      private[catalogue] def rawOf(value: Km): Double = unwrap(value)

    type YearGap = YearGap.T
    object YearGap extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): YearGap = carry(raw)
      private[catalogue] def rawOf(value: YearGap): Long = unwrap(value)

  final case class Candidate(
      eventId: Event.Id,
      citekey: Event.Citekey,
      score: Candidate.Score,
      status: Candidate.Status,
      findings: Vector[Candidate.Finding],
      passages: Vector[Candidate.Passage],
      reasons: Vector[Candidate.Reason],
      title: Option[Candidate.Title]
  )

  object Candidate:
    type Score = Score.T
    object Score extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Score = carry(raw)
      private[catalogue] def rawOf(value: Score): Double = unwrap(value)

    enum Status(val wire: Status.Wire) derives CanEqual:
      case Proposed extends Status(Status.Wire("proposed"))
      case Confirmed extends Status(Status.Wire("confirmed"))
      case Rejected extends Status(Status.Wire("rejected"))

    object Status:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      def parse(wire: Wire): Option[Status] = values.find(_.wire == wire)

    type Finding = Finding.T
    object Finding extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Finding = carry(raw)
      private[catalogue] def rawOf(value: Finding): String = unwrap(value)

    final case class Passage(
        name: Passage.Name,
        quote: Passage.Quote,
        start: Passage.Start,
        end: Passage.End,
        context: Passage.Context
    )

    object Passage:
      type Name = Name.T
      object Name extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Name = carry(raw)
        private[catalogue] def rawOf(value: Name): String = unwrap(value)

      type Quote = Quote.T
      object Quote extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Quote = carry(raw)
        private[catalogue] def rawOf(value: Quote): String = unwrap(value)

      type Start = Start.T
      object Start extends Newtype[Long, Pure]:
        private[catalogue] def lifted(raw: Long): Start = carry(raw)
        private[catalogue] def rawOf(value: Start): Long = unwrap(value)

      type End = End.T
      object End extends Newtype[Long, Pure]:
        private[catalogue] def lifted(raw: Long): End = carry(raw)
        private[catalogue] def rawOf(value: End): Long = unwrap(value)

      type Context = Context.T
      object Context extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Context = carry(raw)
        private[catalogue] def rawOf(value: Context): String = unwrap(value)

    type Reason = Reason.T
    object Reason extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Reason = carry(raw)
      private[catalogue] def rawOf(value: Reason): String = unwrap(value)

    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Title = carry(raw)
      private[catalogue] def rawOf(value: Title): String = unwrap(value)

  final case class Correction(
      id: Correction.Id,
      targetKind: Correction.TargetKind,
      targetId: Correction.TargetId,
      field: Correction.Field,
      value: Correction.Value,
      upstream: Option[Correction.Upstream],
      upstreamValue: Correction.UpstreamValue,
      upstreamNow: Option[Correction.UpstreamNow],
      status: Correction.Status,
      label: Option[Correction.Label],
      createdAt: Correction.CreatedAt,
      checkedAt: Option[Correction.CheckedAt]
  )

  object Correction:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): Id = carry(raw)
      private[catalogue] def rawOf(value: Id): Long = unwrap(value)

    type TargetKind = TargetKind.T
    object TargetKind extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): TargetKind = carry(raw)
      private[catalogue] def rawOf(value: TargetKind): String = unwrap(value)
      val Event: TargetKind = carry("event")

    type TargetId = TargetId.T
    object TargetId extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): TargetId = carry(raw)
      private[catalogue] def rawOf(value: TargetId): String = unwrap(value)

    type Field = Field.T
    object Field extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Field = carry(raw)
      private[catalogue] def rawOf(value: Field): String = unwrap(value)

    type Value = Value.T
    object Value extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Value = carry(raw)
      private[catalogue] def rawOf(value: Value): String = unwrap(value)

    type Upstream = Upstream.T
    object Upstream extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Upstream = carry(raw)
      private[catalogue] def rawOf(value: Upstream): String = unwrap(value)

    type UpstreamValue = UpstreamValue.T
    object UpstreamValue extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): UpstreamValue = carry(raw)
      private[catalogue] def rawOf(value: UpstreamValue): String = unwrap(value)

    type UpstreamNow = UpstreamNow.T
    object UpstreamNow extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): UpstreamNow = carry(raw)
      private[catalogue] def rawOf(value: UpstreamNow): String = unwrap(value)

    enum Status derives CanEqual:
      case Active, Agreed, Conflict

    object Status:
      type Raw = Raw.T
      object Raw extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Raw = carry(raw)
        private[catalogue] def rawOf(value: Raw): String = unwrap(value)

      def parse(raw: Raw): Option[Status] =
        Raw.rawOf(raw).trim.toLowerCase(Locale.ROOT) match
          case "active"   => Some(Status.Active)
          case "agreed"   => Some(Status.Agreed)
          case "conflict" => Some(Status.Conflict)
          case _          => None

      def known: Vector[Raw] = Vector(Raw.lifted("active"), Raw.lifted("agreed"), Raw.lifted("conflict"))

    enum Outcome derives CanEqual:
      case Keep, Retire, Conflict

    def reconcile(
        value: Event.Correction.Value,
        upstreamThen: Event.Correction.UpstreamValue,
        upstreamNow: Event.Correction.UpstreamValue
    ): Outcome =
      if Event.Correction.UpstreamValue.rawOf(upstreamNow) == Event.Correction.Value.rawOf(value) then Outcome.Retire
      else if Event.Correction.UpstreamValue.rawOf(upstreamNow) == Event.Correction.UpstreamValue.rawOf(upstreamThen)
      then Outcome.Keep
      else Outcome.Conflict

    def statusOf(outcome: Outcome): Status = outcome match
      case Outcome.Keep     => Status.Active
      case Outcome.Retire   => Status.Agreed
      case Outcome.Conflict => Status.Conflict

    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Label = carry(raw)
      private[catalogue] def rawOf(value: Label): String = unwrap(value)

    type CreatedAt = CreatedAt.T
    object CreatedAt extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): CreatedAt = carry(raw)
      private[catalogue] def rawOf(value: CreatedAt): String = unwrap(value)

    type CheckedAt = CheckedAt.T
    object CheckedAt extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): CheckedAt = carry(raw)
      private[catalogue] def rawOf(value: CheckedAt): String = unwrap(value)

    final case class Page(total: Page.Total, corrections: Vector[Correction])

    object Page:
      type Total = Total.T
      object Total extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Total = carry(raw)
        private[catalogue] def rawOf(value: Total): Int = unwrap(value)

  final case class CatalogueRecord(
      provider: CatalogueRecord.Provider,
      providerId: CatalogueRecord.ProviderId,
      url: Option[CatalogueRecord.Url],
      label: Event.Label,
      kind: Event.Kind,
      timeSpan: Event.TimeSpan,
      central: Option[Event.Central],
      plusMinus: Option[Event.PlusMinus],
      datingMethod: Option[Event.DatingMethod],
      lat: Option[Place.Lat],
      lon: Option[Place.Lon],
      vei: Option[CatalogueRecord.Vei],
      magnitude: Option[CatalogueRecord.Magnitude],
      deaths: Option[CatalogueRecord.Deaths],
      historicity: Event.Historicity,
      description: Option[Event.Description],
      names: Vector[Event.Names],
      wikidata: Option[Event.Wikidata],
      group: Option[CatalogueRecord.Group],
      raw: CatalogueRecord.Raw
  )

  object CatalogueRecord:
    type Provider = Provider.T
    object Provider extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Provider = carry(raw)
      private[catalogue] def rawOf(value: Provider): String = unwrap(value)

    type ProviderId = ProviderId.T
    object ProviderId extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ProviderId = carry(raw)
      private[catalogue] def rawOf(value: ProviderId): String = unwrap(value)

    type Url = Url.T
    object Url extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Url = carry(raw)
      private[catalogue] def rawOf(value: Url): String = unwrap(value)

    type Vei = Vei.T
    object Vei extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Vei = carry(raw)
      private[catalogue] def rawOf(value: Vei): Int = unwrap(value)

    type Magnitude = Magnitude.T
    object Magnitude extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Magnitude = carry(raw)
      private[catalogue] def rawOf(value: Magnitude): Double = unwrap(value)

    type Deaths = Deaths.T
    object Deaths extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): Deaths = carry(raw)
      private[catalogue] def rawOf(value: Deaths): Long = unwrap(value)

    type Group = Group.T
    object Group extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Group = carry(raw)
      private[catalogue] def rawOf(value: Group): String = unwrap(value)

    type Raw = Raw.T
    object Raw extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Raw = carry(raw)
      private[catalogue] def rawOf(value: Raw): String = unwrap(value)

  final case class CatalogueInfo(
      id: CatalogueInfo.Id,
      title: CatalogueInfo.Title,
      licence: CatalogueInfo.Licence,
      citation: CatalogueInfo.Citation,
      home: CatalogueInfo.Home
  )

  object CatalogueInfo:
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Id = carry(raw)
      private[catalogue] def rawOf(value: Id): String = unwrap(value)

    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Title = carry(raw)
      private[catalogue] def rawOf(value: Title): String = unwrap(value)

    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Licence = carry(raw)
      private[catalogue] def rawOf(value: Licence): String = unwrap(value)

    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Citation = carry(raw)
      private[catalogue] def rawOf(value: Citation): String = unwrap(value)

    type Home = Home.T
    object Home extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Home = carry(raw)
      private[catalogue] def rawOf(value: Home): String = unwrap(value)

  final case class Lead(
      eventId: Event.Id,
      label: Event.Label,
      kind: Event.Kind,
      tier: Event.Tier,
      years: Lead.Years,
      text: Lead.Text,
      actions: Vector[Lead.Action],
      findingsNear: Lead.FindingsNear,
      candidates: Lead.Candidates
  )

  object Lead:
    type Years = Years.T
    object Years extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Years = carry(raw)
      private[catalogue] def rawOf(value: Years): String = unwrap(value)

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Text = carry(raw)
      private[catalogue] def rawOf(value: Text): String = unwrap(value)

    type FindingsNear = FindingsNear.T
    object FindingsNear extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): FindingsNear = carry(raw)
      private[catalogue] def rawOf(value: FindingsNear): Int = unwrap(value)

    type Candidates = Candidates.T
    object Candidates extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Candidates = carry(raw)
      private[catalogue] def rawOf(value: Candidates): Int = unwrap(value)

    final case class Action(
        kind: Action.Kind,
        label: Action.Label,
        command: Action.Command,
        query: Option[Action.Query]
    )

    object Action:
      type Kind = Kind.T
      object Kind extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Kind = carry(raw)
        private[catalogue] def rawOf(value: Kind): String = unwrap(value)

      type Label = Label.T
      object Label extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Label = carry(raw)
        private[catalogue] def rawOf(value: Label): String = unwrap(value)

      type Command = Command.T
      object Command extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Command = carry(raw)
        private[catalogue] def rawOf(value: Command): String = unwrap(value)

      type Query = Query.T
      object Query extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Query = carry(raw)
        private[catalogue] def rawOf(value: Query): String = unwrap(value)

    final case class Page(total: Page.Total, leads: Vector[Lead])

    object Page:
      type Total = Total.T
      object Total extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Total = carry(raw)
        private[catalogue] def rawOf(value: Total): Int = unwrap(value)

  final case class Entry(
      event: Event,
      parent: Option[Event],
      children: Vector[Event],
      datings: Vector[Event.Dating],
      edges: Vector[Event.Edge],
      participants: Vector[Event.Participant],
      corrections: Vector[Event.Correction],
      catalogueRefs: Vector[Event.CatalogueRef],
      sources: Vector[Event.SourceRef],
      findings: Vector[Event.FindingRef],
      candidates: Vector[Event.Candidate],
      lead: Option[Event.Lead],
      articles: Vector[String],
      media: Vector[String]
  )

  final case class CatalogueRef(
      provider: Event.Catalogue,
      providerId: CatalogueRef.ProviderId,
      url: Option[CatalogueRef.Url],
      title: CatalogueRef.Title,
      licence: CatalogueRef.Licence,
      citation: CatalogueRef.Citation,
      vei: Option[CatalogueRef.Vei],
      magnitude: Option[CatalogueRef.Magnitude],
      deaths: Option[CatalogueRef.Deaths],
      retrievedAt: Option[CatalogueRef.RetrievedAt]
  )

  object CatalogueRef:
    type ProviderId = ProviderId.T
    object ProviderId extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): ProviderId = carry(raw)
      private[catalogue] def rawOf(value: ProviderId): String = unwrap(value)

    type Url = Url.T
    object Url extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Url = carry(raw)
      private[catalogue] def rawOf(value: Url): String = unwrap(value)

    type Title = Title.T
    object Title extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Title = carry(raw)
      private[catalogue] def rawOf(value: Title): String = unwrap(value)

    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Licence = carry(raw)
      private[catalogue] def rawOf(value: Licence): String = unwrap(value)

    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Citation = carry(raw)
      private[catalogue] def rawOf(value: Citation): String = unwrap(value)

    type RetrievedAt = RetrievedAt.T
    object RetrievedAt extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): RetrievedAt = carry(raw)
      private[catalogue] def rawOf(value: RetrievedAt): String = unwrap(value)

    type Vei = Vei.T
    object Vei extends Newtype[Int, Pure]:
      private[catalogue] def lifted(raw: Int): Vei = carry(raw)
      private[catalogue] def rawOf(value: Vei): Int = unwrap(value)

    type Magnitude = Magnitude.T
    object Magnitude extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Magnitude = carry(raw)
      private[catalogue] def rawOf(value: Magnitude): Double = unwrap(value)

    type Deaths = Deaths.T
    object Deaths extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): Deaths = carry(raw)
      private[catalogue] def rawOf(value: Deaths): Long = unwrap(value)

  final case class Query(
      filter: Query.Filter = Query.Filter(),
      scope: Place.Scope = Place.Scope.empty,
      text: Option[Query.Text] = None,
      kind: Option[Query.Kind] = None,
      historicity: Option[Query.Historicity] = None,
      placeId: Option[Place.Id] = None,
      tier: Option[Query.Tier] = None,
      context: Query.Context = Query.Context.Off,
      area: Option[Query.Area] = None
  ):
    def normalized: Query =
      this
        .modify(_.filter)
        .using(_.normalized)
        .modify(_.text)
        .using(_.map(v => Query.Text.lifted(Query.Text.rawOf(v).trim)).filter(v => Query.Text.rawOf(v).nonEmpty))
        .modify(_.kind)
        .using(_.map(v => Query.Kind.lifted(Query.Kind.rawOf(v).trim)).filter(v => Query.Kind.rawOf(v).nonEmpty))
        .modify(_.historicity)
        .using(
          _.map(v => Query.Historicity.lifted(Query.Historicity.rawOf(v).trim)).filter(v =>
            Query.Historicity.rawOf(v).nonEmpty
          )
        )
        .modify(_.placeId)
        .using(_.flatMap(Place.Id.normalized))
        .modify(_.tier)
        .using(_.map(v => Query.Tier.lifted(Query.Tier.rawOf(v).trim)).filter(v => Query.Tier.rawOf(v).nonEmpty))

  object Query:
    final case class Filter(
        q: Option[Filter.Q] = None,
        tags: Vector[Filter.Tags] = Vector.empty,
        places: Vector[Filter.Places] = Vector.empty,
        from: Option[Year] = None,
        to: Option[Year] = None,
        title: Option[Filter.Title] = None,
        limit: Option[Filter.Limit] = None,
        offset: Option[Filter.Offset] = None,
        namedPlaces: Map[Place.Name.Value, Vector[Place.Id]] = Map.empty
    ):
      def normalized: Filter =
        val (lower, upper) = (from, to) match
          case (Some(a), Some(b)) if Ordering[Year].gt(a, b) => (Some(b), Some(a))
          case _                                             => (from, to)
        this
          .modify(_.from)
          .setTo(lower)
          .modify(_.to)
          .setTo(upper)
          .modify(_.q)
          .using(_.map(v => Filter.Q.lifted(Filter.Q.rawOf(v).trim)).filter(v => Filter.Q.rawOf(v).nonEmpty))
          .modify(_.tags)
          .using(_.flatMap(v => Filter.Tags.rawOf(v).split(",")).map(_.trim).filter(_.nonEmpty).map(Filter.Tags.lifted))
          .modify(_.places)
          .using(
            _.flatMap(v => Filter.Places.rawOf(v).split(",")).map(_.trim).filter(_.nonEmpty).map(Filter.Places.lifted)
          )
          .modify(_.title)
          .using(
            _.map(v => Filter.Title.lifted(Filter.Title.rawOf(v).trim)).filter(v => Filter.Title.rawOf(v).nonEmpty)
          )

      private[catalogue] def isEmpty: Boolean =
        q.forall(v => Filter.Q.rawOf(v).trim.isEmpty) && tags.isEmpty && places.isEmpty &&
          title.forall(v => Filter.Title.rawOf(v).trim.isEmpty) && from.isEmpty && to.isEmpty

    object Filter:
      type Q = Q.T
      object Q extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Q = carry(raw)
        private[catalogue] def rawOf(value: Q): String = unwrap(value)

      type Tags = Tags.T
      object Tags extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Tags = carry(raw)
        private[catalogue] def rawOf(value: Tags): String = unwrap(value)

      type Places = Places.T
      object Places extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Places = carry(raw)
        private[catalogue] def rawOf(value: Places): String = unwrap(value)

      type Title = Title.T
      object Title extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Title = carry(raw)
        private[catalogue] def rawOf(value: Title): String = unwrap(value)

      type Limit = Limit.T
      object Limit extends Newtype[Int, Pure]:
        private[catalogue] def lifted(raw: Int): Limit = carry(raw)
        private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

      type Offset = Offset.T
      object Offset extends Newtype[Int, Pure]:
        private[catalogue] def lifted(raw: Int): Offset = carry(raw)
        private[catalogue] def rawOf(value: Offset): Int = unwrap(value)

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Text = carry(raw)
      private[catalogue] def rawOf(value: Text): String = unwrap(value)

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Kind = carry(raw)
      private[catalogue] def rawOf(value: Kind): String = unwrap(value)

    type Historicity = Historicity.T
    object Historicity extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Historicity = carry(raw)
      private[catalogue] def rawOf(value: Historicity): String = unwrap(value)

    type Tier = Tier.T
    object Tier extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Tier = carry(raw)
      private[catalogue] def rawOf(value: Tier): String = unwrap(value)

    enum Context derives CanEqual:
      case On, Off

    final case class Area(minLon: Place.Lon, minLat: Place.Lat, maxLon: Place.Lon, maxLat: Place.Lat) derives CanEqual

    object Area:
      type Raw = Raw.T
      object Raw extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Raw = carry(raw)
        private[catalogue] def rawOf(value: Raw): String = unwrap(value)

      def parse(raw: Raw): Option[Area] =
        Raw.rawOf(raw).split(",").toVector.map(_.trim) match
          case Vector(a, b, c, d) =>
            for
              minLon <- num(a).map(Place.Lon.lifted)
              minLat <- num(b).map(Place.Lat.lifted)
              maxLon <- num(c).map(Place.Lon.lifted)
              maxLat <- num(d).map(Place.Lat.lifted)
            yield Area(minLon = minLon, minLat = minLat, maxLon = maxLon, maxLat = maxLat)
          case _ => None

      private def num(raw: String): Option[Double] = raw.toDoubleOption

    trait SourceFilter:
      def sourceKeys(filter: Filter, scope: Place.Scope)(using ReadTx): Either[Problems, Option[Vector[Citekey]]]

    object SourceFilter:
      def none: SourceFilter = new SourceFilter:
        def sourceKeys(filter: Filter, scope: Place.Scope)(using ReadTx): Either[Problems, Option[Vector[Citekey]]] =
          Right(None)

  type Malformed = Malformed.T
  object Malformed extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Malformed = carry(raw)
    private[catalogue] def rawOf(value: Malformed): String = unwrap(value)

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(id: Id)
    case UnknownStatus(raw: Malformed, known: Vector[Malformed])
    case MalformedYear(raw: Malformed)
    case MalformedGeometry
    case UnknownScale(raw: Malformed, known: Vector[Malformed])
    case AlreadyExists(id: Id)
    case Aliased(id: Id, current: Id)

    def outcome: Outcome = this match
      case Missing(_)          => Outcome.NotFound
      case UnknownStatus(_, _) => Outcome.Usage
      case MalformedYear(_)    => Outcome.Usage
      case MalformedGeometry   => Outcome.Usage
      case UnknownScale(_, _)  => Outcome.Usage
      case AlreadyExists(_)    => Outcome.Conflict
      case Aliased(_, _)       => Outcome.Conflict

  final class Referable(events: EventService) extends IdentityReferable.Owner:
    def kind: Reference.Kind = Reference.Kind.Event

    def known(
        keys: Set[Reference.Key],
        uids: Set[EntityId[Record]]
    ): Either[Problems, IdentityReferable.Known] =
      val ids: Set[Event.Id] = keys.flatMap(key => Event.Id.lift.parsed(key).toOption)
      for
        labels <- events.knownLabels(ids)
        aliases <- events.aliasMap
      yield IdentityReferable.Known(
        live = labels.map((id, label) =>
          Reference.Key.lift.carried(id) -> IdentityReferable.Kept(
            uid = None,
            title = Reference.Label.lift.carried(label)
          )
        ),
        aliases = aliases.map((alias, current) =>
          Reference.Key.lift.carried(Event.Id.lifted(alias)) -> Reference.Key.lift.carried(current)
        )
      )
