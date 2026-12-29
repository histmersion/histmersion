package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id as EntityId
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.Newtype
import util.database.SharedState
import util.identity.{Record, Referable as IdentityReferable, Reference}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.annotation.tailrec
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
    val Wikidata: Catalogue = carry("wikidata")

  final case class Renamed(from: Id, to: Id)

  final case class Labelled(label: Label, uid: Option[EntityId[Record]])

  type Wikidata = Wikidata.T
  object Wikidata extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Wikidata = carry(raw)
    private[catalogue] def rawOf(value: Wikidata): String = unwrap(value)

    def checked(value: Wikidata): Either[Problems, Wikidata] =
      val trimmed = unwrap(value).trim
      if trimmed.matches("Q[1-9][0-9]*") then Right(carry(trimmed))
      else Left(NonEmptyVector.one(Problem.MalformedWikidata(Malformed.lifted(trimmed))))

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Geometry = carry(raw)
    private[catalogue] def rawOf(value: Geometry): String = unwrap(value)

    trait Codec:
      def parse(document: Geometry): Either[Problems, Shape]
      def outline(document: Geometry, tolerance: EventService.GeoTolerance): Either[Problems, Geo.Outline]
      def point(at: Place.Point): Geometry

    def same(one: Geometry, other: Geometry, codec: Codec): Either[Problems, Boolean] =
      for
        first <- codec.parse(one)
        second <- codec.parse(other)
      yield first == second

    def stated(
        geometry: Option[Geometry],
        lat: Option[Place.Lat],
        lon: Option[Place.Lon],
        codec: Codec
    ): Either[Problems, Option[Geometry]] =
      (geometry.filter(document => unwrap(document).trim.nonEmpty), lat, lon) match
        case (Some(_), Some(_), _) | (Some(_), _, Some(_)) => Left(NonEmptyVector.one(Problem.GeometryAndPoint))
        case (Some(document), None, None)                  => Right(Some(document))
        case (None, Some(latitude), Some(longitude))       =>
          val latOk = Place.Lat.rawOf(latitude) >= -90.0 && Place.Lat.rawOf(latitude) <= 90.0
          val lonOk = Place.Lon.rawOf(longitude) >= -180.0 && Place.Lon.rawOf(longitude) <= 180.0
          if latOk && lonOk then Right(Some(codec.point(Place.Point(latitude, longitude))))
          else Left(NonEmptyVector.one(Place.Problem.PointOutOfRange(latitude, longitude)))
        case (None, None, None)                            => Right(None)
        case (None, Some(_), None) | (None, None, Some(_)) => Left(NonEmptyVector.one(Problem.PartialPoint))

    final case class Shape(
        kind: Shape.Kind,
        points: Vector[Place.Point] = Vector.empty,
        lines: Vector[Vector[Place.Point]] = Vector.empty,
        areas: Vector[Vector[Vector[Place.Point]]] = Vector.empty
    ) derives CanEqual:
      private def vertices: Vector[Place.Point] = points ++ lines.flatten ++ areas.flatten.flatten

      private[events] def hasOutline: Boolean = kind == Shape.Kind.Polygon || kind == Shape.Kind.MultiPolygon

      private[events] def overlaps(area: Query.Area): Boolean =
        val all = vertices
        all.nonEmpty &&
        all.map(point => Place.Lon.rawOf(point.lon)).min <= Place.Lon.rawOf(area.maxLon) &&
        all.map(point => Place.Lon.rawOf(point.lon)).max >= Place.Lon.rawOf(area.minLon) &&
        all.map(point => Place.Lat.rawOf(point.lat)).min <= Place.Lat.rawOf(area.maxLat) &&
        all.map(point => Place.Lat.rawOf(point.lat)).max >= Place.Lat.rawOf(area.minLat)

      private[catalogue] def anchor: Option[Place.Point] =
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
              (point((left + right) / 2.0, y = y), right - left)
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
        lo <- Year.lift.parsed(RawYear.lifted(a.rawValue.min(b.rawValue))).toOption
        hi <- Year.lift.parsed(RawYear.lifted(a.rawValue.max(b.rawValue))).toOption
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
  ):
    def stated: Vector[Correction.Value] =
      Vector(
        Correction.Value.Label(label),
        Correction.Value.Kind(EventTaxonomy.canonical(kind)),
        Correction.Value.TimeSpan(timeSpan),
        Correction.Value.Historicity(historicity),
        Correction.Value.Description(description),
        Correction.Value.Geometry(geometry)
      )

    def lastOfEach: Put =
      this
        .modify(_.datings)
        .setTo(Event.lastOfEach(datings)(_.citekey))
        .modify(_.edges)
        .setTo(Event.lastOfEach(edges)(edge => (edge.srcId, edge.dstId, edge.kind)))
        .modify(_.participants)
        .setTo(Event.lastOfEach(participants)(participant => (participant.actor, participant.role)))

    def references: Vector[Link] = Event.referencesOf(placeId, parentId, edges)

  final case class Patch(
      label: Option[Event.Label],
      kind: Option[Event.Kind],
      timeSpan: Option[Event.TimeSpan],
      historicity: Option[Event.Historicity],
      geometry: Option[Patch.Change[Event.Geometry]],
      placeId: Option[Place.Id],
      parentId: Option[Event.Id],
      description: Option[Patch.Change[Event.Description]],
      citekey: Option[Event.Citekey],
      scale: Option[Patch.Change[Event.Scale]],
      wikidata: Option[Patch.Change[Event.Wikidata]],
      datings: Option[Vector[Event.Dating]],
      edges: Option[Vector[Event.Edge]],
      participants: Option[Vector[Event.Participant]]
  ):
    def stated: Vector[Correction.Value] =
      Vector(
        label.map(Correction.Value.Label(_)),
        kind.map(value => Correction.Value.Kind(EventTaxonomy.canonical(value))),
        timeSpan.map(Correction.Value.TimeSpan(_)),
        historicity.map(Correction.Value.Historicity(_)),
        description.map(change => Correction.Value.Description(Patch.Change.kept(change))),
        geometry.map(change => Correction.Value.Geometry(Patch.Change.kept(change)))
      ).flatten

    def duplicates: Vector[Problem] =
      datings.toVector.flatMap(rows => Event.repeated(rows)(_.citekey).map(Problem.DuplicateDating(_))) ++
        edges.toVector.flatMap(rows =>
          Event
            .repeated(rows)(edge => (edge.srcId, edge.dstId, edge.kind))
            .map((src, dst, kind) => Problem.DuplicateEdge(src = src, dst = dst, kind))
        ) ++
        participants.toVector.flatMap(rows =>
          Event
            .repeated(rows)(participant => (participant.actor, participant.role))
            .map((actor, role) => Problem.DuplicateParticipant(actor, role))
        )

    def references: Vector[Link] = Event.referencesOf(placeId, parentId, edges.getOrElse(Vector.empty))

  object Patch:
    enum Change[+A]:
      case Set(value: A)
      case Clear

    object Change:
      def kept[A](change: Change[A]): Option[A] = change match
        case Change.Set(value) => Some(value)
        case Change.Clear      => None

  enum Link derives CanEqual:
    case ToPlace(id: Place.Id)
    case ToEvent(id: Event.Id)

  private def referencesOf(
      placeId: Option[Place.Id],
      parentId: Option[Event.Id],
      edges: Vector[Edge]
  ): Vector[Link] =
    (placeId.map(Link.ToPlace(_)).toVector ++ parentId.map(Link.ToEvent(_)).toVector ++
      edges.flatMap(edge => Vector(Link.ToEvent(edge.srcId), Link.ToEvent(edge.dstId)))).distinct

  private def lastOfEach[A, K](rows: Vector[A])(key: A -> K): Vector[A] =
    rows.reverse.distinctBy(key).reverse

  private def repeated[A, K](rows: Vector[A])(key: A -> K): Vector[K] =
    val keys = rows.map(key)
    keys.diff(keys.distinct).distinct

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
      val OwnGeometry: Anchor = carry("event")
      val PlaceGeometry: Anchor = carry("place")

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
    trait Source:
      def located: Either[Problems, Vector[Located]]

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
      private[catalogue] def between(from: Place.Point, to: Place.Point): Km = Geodesy.distance(from = from, to = to)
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
      value: Correction.Value,
      upstream: Option[Event.Catalogue],
      upstreamValue: Correction.Value,
      upstreamNow: Option[Correction.Value],
      status: Correction.Status,
      label: Option[Correction.Label],
      createdAt: Correction.CreatedAt,
      checkedAt: Option[Correction.CheckedAt]
  ):
    def field: Correction.Field = value.field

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
      def of(id: Event.Id): TargetId = carry(Event.Id.rawOf(id))

    enum Field(val wire: Field.Wire) derives CanEqual:
      case Label extends Field(Field.Wire("label"))
      case Kind extends Field(Field.Wire("kind"))
      case TimeSpan extends Field(Field.Wire("timeSpan"))
      case Historicity extends Field(Field.Wire("historicity"))
      case Description extends Field(Field.Wire("description"))
      case Geometry extends Field(Field.Wire("geometry"))

    object Field:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      def parse(wire: Wire): Option[Field] = values.find(_.wire == wire)

    enum Value derives CanEqual:
      case Label(value: Event.Label)
      case Kind(value: Event.Kind)
      case TimeSpan(value: Event.TimeSpan)
      case Historicity(value: Event.Historicity)
      case Description(value: Option[Event.Description])
      case Geometry(value: Option[Event.Geometry])

      def field: Field = this match
        case Value.Label(_)       => Field.Label
        case Value.Kind(_)        => Field.Kind
        case Value.TimeSpan(_)    => Field.TimeSpan
        case Value.Historicity(_) => Field.Historicity
        case Value.Description(_) => Field.Description
        case Value.Geometry(_)    => Field.Geometry

    object Value:
      def upstreamOf(record: CatalogueRecord, codec: Event.Geometry.Codec): Vector[Value] =
        Vector(
          Label(record.label),
          Kind(EventTaxonomy.canonical(record.kind)),
          TimeSpan(record.timeSpan),
          Historicity(record.historicity),
          Description(record.description),
          Geometry(record.point.map(codec.point))
        )

      def same(one: Value, other: Value, codec: Event.Geometry.Codec): Either[Problems, Boolean] =
        (one, other) match
          case (Geometry(Some(first)), Geometry(Some(second))) =>
            Event.Geometry.same(one = first, other = second, codec = codec)
          case _ => Right(one == other)

    enum Status(val wire: Status.Wire) derives CanEqual:
      case Active extends Status(Status.Wire("active"))
      case Agreed extends Status(Status.Wire("agreed"))
      case Conflict extends Status(Status.Wire("conflict"))

    object Status:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      type Raw = Raw.T
      object Raw extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Raw = carry(raw)
        private[catalogue] def rawOf(value: Raw): String = unwrap(value)

      def parse(raw: Raw): Option[Status] =
        val asked = Raw.rawOf(raw).trim.toLowerCase(Locale.ROOT)
        values.find(status => Raw.lift.carried(status.wire) == Raw.lifted(asked))

      def ofWire(wire: Wire): Option[Status] = values.find(_.wire == wire)

      def known: Vector[Raw] = values.toVector.map(status => Raw.lift.carried(status.wire))

      def applied: Vector[Status] = Vector(Active, Conflict)

    enum Outcome derives CanEqual:
      case Keep, Retire, Conflict

    def reconcile(
        value: Value,
        upstreamThen: Value,
        upstreamNow: Value,
        codec: Event.Geometry.Codec
    ): Either[Problems, Outcome] =
      Value.same(one = upstreamNow, other = value, codec = codec).flatMap { agrees =>
        if agrees then Right(Outcome.Retire)
        else
          Value
            .same(one = upstreamNow, other = upstreamThen, codec = codec)
            .map(unchanged => if unchanged then Outcome.Keep else Outcome.Conflict)
      }

    def statusOf(outcome: Outcome): Status = outcome match
      case Outcome.Keep     => Status.Active
      case Outcome.Retire   => Status.Agreed
      case Outcome.Conflict => Status.Conflict

    final case class Reconciled(correction: Correction, outcome: Outcome)

    final case class Applied(reconciled: Vector[Reconciled], kept: Vector[Value]):
      def counts: Counts = Counts.of(reconciled.map(_.outcome))

    def applied(
        corrections: Vector[Correction],
        upstream: Vector[Value],
        checkedAt: CheckedAt,
        codec: Event.Geometry.Codec
    ): Either[Problems, Applied] =
      @tailrec
      def loop(rest: List[Correction], done: Vector[Reconciled]): Either[Problems, Vector[Reconciled]] =
        rest match
          case Nil                                                               => Right(done)
          case correction :: tail if !Status.applied.contains(correction.status) => loop(tail, done)
          case correction :: tail                                                =>
            upstream.find(_.field == correction.field) match
              case None      => loop(tail, done)
              case Some(now) =>
                reconcile(
                  value = correction.value,
                  upstreamThen = correction.upstreamValue,
                  upstreamNow = now,
                  codec = codec
                ) match
                  case Left(problems) => Left(problems)
                  case Right(outcome) =>
                    val checked = correction
                      .modify(_.status)
                      .setTo(statusOf(outcome))
                      .modify(_.upstreamNow)
                      .setTo(Some(now))
                      .modify(_.checkedAt)
                      .setTo(Some(checkedAt))
                    loop(tail, done :+ Reconciled(checked, outcome))
      loop(corrections.toList, Vector.empty).map { reconciled =>
        Applied(
          reconciled,
          reconciled.collect { case Reconciled(correction, outcome) if outcome != Outcome.Retire => correction.value }
        )
      }

    enum Write derives CanEqual:
      case Drop(field: Field)
      case Upsert(value: Value, upstreamValue: Value)

    def written(
        stated: Vector[Value],
        upstream: Vector[Value],
        codec: Event.Geometry.Codec
    ): Either[Problems, Vector[Write]] =
      @tailrec
      def loop(rest: List[Value], done: Vector[Write]): Either[Problems, Vector[Write]] =
        rest match
          case Nil           => Right(done)
          case value :: tail =>
            upstream.find(_.field == value.field) match
              case None             => loop(tail, done)
              case Some(catalogued) =>
                Value.same(one = value, other = catalogued, codec = codec) match
                  case Left(problems) => Left(problems)
                  case Right(agrees)  =>
                    val write =
                      if agrees then Write.Drop(value.field)
                      else Write.Upsert(value = value, upstreamValue = catalogued)
                    loop(tail, done :+ write)
      loop(stated.toList, Vector.empty)

    final case class Counts(kept: Counts.Kept, retired: Counts.Retired, conflicts: Counts.Conflicts):
      def plus(other: Counts): Counts =
        Counts(
          Counts.Kept.counted(Counts.Kept.rawOf(kept) + Counts.Kept.rawOf(other.kept)),
          Counts.Retired.counted(Counts.Retired.rawOf(retired) + Counts.Retired.rawOf(other.retired)),
          Counts.Conflicts.counted(Counts.Conflicts.rawOf(conflicts) + Counts.Conflicts.rawOf(other.conflicts))
        )

    object Counts:
      type Kept = Kept.T
      object Kept extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Kept = carry(raw)
        private[catalogue] def rawOf(value: Kept): Int = unwrap(value)

      type Retired = Retired.T
      object Retired extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Retired = carry(raw)
        private[catalogue] def rawOf(value: Retired): Int = unwrap(value)

      type Conflicts = Conflicts.T
      object Conflicts extends Newtype[Int, Pure]:
        private[catalogue] def counted(raw: Int): Conflicts = carry(raw)
        private[catalogue] def rawOf(value: Conflicts): Int = unwrap(value)

      def none: Counts = Counts(Kept.counted(0), Retired.counted(0), Conflicts.counted(0))

      def of(outcomes: Vector[Outcome]): Counts =
        Counts(
          Kept.counted(outcomes.count(_ == Outcome.Keep)),
          Retired.counted(outcomes.count(_ == Outcome.Retire)),
          Conflicts.counted(outcomes.count(_ == Outcome.Conflict))
        )

    def conflictOrder(corrections: Vector[Correction]): Vector[Correction] =
      corrections
        .filter(_.status == Status.Conflict)
        .sortBy(correction => (correction.targetId, correction.field.wire))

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
      provider: Event.Catalogue,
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
      raw: Option[CatalogueRecord.Raw]
  ):
    def key: CatalogueRecord.Key = CatalogueRecord.Key(provider, providerId)

    def point: Option[Place.Point] = lat.zip(lon).map((latitude, longitude) => Place.Point(latitude, longitude))

    def eventId: Event.Id = CatalogueRecord.eventIdOf(key)

  object CatalogueRecord:
    final case class Key(provider: Event.Catalogue, providerId: ProviderId) derives CanEqual

    object Key:
      given Ordering[Key] = Ordering.by(key => (key.provider, key.providerId))

    def eventIdOf(key: Key): Event.Id =
      Event.Id.lifted(
        (Event.Catalogue.rawOf(key.provider) + "_" + ProviderId.rawOf(key.providerId))
          .toLowerCase(Locale.ROOT)
          .replaceAll("[^a-z0-9]+", "_")
          .stripSuffix("_")
      )

    def owner(eventId: Event.Id, catalogue: Event.Catalogue, keys: Vector[Key]): Option[Key] =
      val own = keys.filter(_.provider == catalogue).distinct.sortBy(_.providerId)
      own.find(key => eventIdOf(key) == eventId).orElse(own.headOption)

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

  final case class CatalogueListing(
      id: CatalogueInfo.Id,
      info: Option[CatalogueInfo],
      records: CatalogueListing.Records,
      configuration: CatalogueListing.Configuration
  )

  object CatalogueListing:
    type Records = Records.T
    object Records extends Newtype[Long, Pure]:
      private[catalogue] def counted(n: Long): Records = carry(n)
      private[catalogue] def none: Records = carry(0L)
      private[catalogue] def rawOf(records: Records): Long = unwrap(records)

    enum Configuration derives CanEqual:
      case Configured, Unconfigured

    private[catalogue] def of(
        installed: Vector[CatalogueInfo],
        configured: Vector[CatalogueInfo],
        stored: Vector[(Event.Catalogue, Records)]
    ): Vector[CatalogueListing] =
      def named(id: CatalogueInfo.Id): CatalogueInfo => Boolean =
        info => CatalogueInfo.Id.rawOf(info.id) == CatalogueInfo.Id.rawOf(id)
      def held(id: CatalogueInfo.Id): Records =
        stored
          .collectFirst {
            case (provider, records) if Event.Catalogue.rawOf(provider) == CatalogueInfo.Id.rawOf(id) => records
          }
          .getOrElse(Records.none)
      def configuration(id: CatalogueInfo.Id): Configuration =
        if configured.exists(named(id)) then Configuration.Configured else Configuration.Unconfigured
      val served = installed ++ configured.filterNot(info => installed.exists(named(info.id)))
      val listed = served.map(info => CatalogueListing(info.id, Some(info), held(info.id), configuration(info.id)))
      val gone = stored
        .filterNot((provider, _) =>
          served.exists(info => CatalogueInfo.Id.rawOf(info.id) == Event.Catalogue.rawOf(provider))
        )
        .map((provider, records) =>
          CatalogueListing(CatalogueInfo.Id.lift.carried(provider), None, records, Configuration.Unconfigured)
        )
      listed ++ gone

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

    final case class Nearby(
        eventId: Event.Id,
        label: Event.Label,
        kind: Event.Kind,
        names: Vector[Event.Names],
        years: Years,
        size: Option[Event.Geo.Size],
        findingsNear: FindingsNear,
        provider: CatalogueInfo.Title
    )

    object Nearby:
      final case class Asked(citekeys: Vector[Event.Citekey], period: Option[Period], text: Text)

      final case class Period(start: Year, end: Year)

      object Period:
        private[events] def overlaps(period: Option[Period], first: Year, last: Year): Boolean =
          period.forall(asked => first.rawValue <= asked.end.rawValue && last.rawValue >= asked.start.rawValue)

      type Text = Text.T
      object Text extends Newtype[String, Pure]:
        private[events] def rawOf(value: Text): String = unwrap(value)

      final case class Settings(
          km: EventService.Tolerance.Km,
          largeVei: CatalogueRef.Vei,
          largeMagnitude: CatalogueRef.Magnitude,
          limit: EventService.Limit
      )

      private[events] def large(
          kind: Event.Kind,
          vei: Option[CatalogueRef.Vei],
          magnitude: Option[CatalogueRef.Magnitude],
          settings: Settings
      ): Boolean =
        Event.Kind.rawOf(kind) == "war" ||
          vei.exists(value => CatalogueRef.Vei.rawOf(value) >= CatalogueRef.Vei.rawOf(settings.largeVei)) ||
          magnitude.exists(value =>
            CatalogueRef.Magnitude.rawOf(value) >= CatalogueRef.Magnitude.rawOf(settings.largeMagnitude)
          )

      private[events] def candidates(settings: Settings): Int = EventService.Limit.rawOf(settings.limit).max(0) * 3

      final private[events] case class Found(
          id: Event.Id,
          label: Event.Label,
          kind: Event.Kind,
          names: Vector[Event.Names],
          timeSpan: Event.TimeSpan,
          vei: Option[CatalogueRef.Vei],
          magnitude: Option[CatalogueRef.Magnitude],
          near: FindingsNear,
          provider: Event.Catalogue
      )

      private[events] def of(found: Found, catalogues: Vector[CatalogueInfo]): Nearby =
        Nearby(
          eventId = found.id,
          label = found.label,
          kind = EventTaxonomy.canonical(found.kind),
          names = found.names,
          years = EventLeads.years(found.timeSpan),
          size =
            EventLeads.size(found.vei.map(CatalogueRef.Vei.rawOf), found.magnitude.map(CatalogueRef.Magnitude.rawOf)),
          findingsNear = found.near,
          provider = catalogues
            .find(info => CatalogueInfo.Id.rawOf(info.id) == Event.Catalogue.rawOf(found.provider))
            .fold(CatalogueInfo.Title.lifted(Event.Catalogue.rawOf(found.provider)))(_.title)
        )

      def chosen(found: Vector[Nearby], text: Text, settings: Settings): Vector[Nearby] =
        val written = Text.rawOf(text).toLowerCase(Locale.ROOT)
        def named(lead: Nearby): Boolean =
          (Event.Label.rawOf(lead.label) +: lead.names.map(Event.Names.rawOf))
            .map(_.trim.toLowerCase(Locale.ROOT))
            .filter(_.length >= 4)
            .exists(written.contains)
        found
          .sortBy(lead => (-FindingsNear.rawOf(lead.findingsNear), Event.Id.rawOf(lead.eventId)))
          .take(candidates(settings))
          .filterNot(named)
          .take(EventService.Limit.rawOf(settings.limit).max(0))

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
      media: Vector[String]
  )

  final case class ArticleRef(slug: ArticleRef.Slug, title: ArticleRef.Title, citekey: Citekey)

  object ArticleRef:
    type Slug = Slug.T
    object Slug extends Newtype[String, Pure]

    type Title = Title.T
    object Title extends Newtype[String, Pure]

    trait Citing:
      def citing(citekeys: Vector[Citekey]): Either[Problems, Vector[ArticleRef]]

    object Citing:
      def none: Citing = _ => Right(Vector.empty)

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
      def unregistered: Licence = Licence("licence unknown: the catalogue's plugin is not installed")

    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Citation = carry(raw)
      private[catalogue] def rawOf(value: Citation): String = unwrap(value)
      def unregistered(provider: Event.Catalogue): Citation =
        carry(s"${Event.Catalogue.rawOf(provider)} (catalogue plugin not installed)")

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
        namedPlaces: Map[Place.Name.Value, Vector[Place.Id]] = Map.empty,
        authors: Vector[Filter.Author] = Vector.empty,
        topics: Vector[Filter.Topic] = Vector.empty,
        statuses: Vector[Filter.Status] = Vector.empty,
        published: Filter.Published = Filter.Published(),
        box: Option[Area] = None,
        goal: Option[Filter.Goal] = None
    ):
      private[catalogue] def sourced: Boolean =
        q.nonEmpty || tags.nonEmpty || places.nonEmpty || authors.nonEmpty || topics.nonEmpty || statuses.nonEmpty ||
          published.from.nonEmpty || published.to.nonEmpty || box.nonEmpty || goal.nonEmpty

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
          .modify(_.authors)
          .using(_.flatMap(v => Filter.pieces(Filter.Author.rawOf(v))).map(Filter.Author.lifted))
          .modify(_.topics)
          .using(_.flatMap(v => Filter.pieces(Filter.Topic.rawOf(v))).map(Filter.Topic.lifted))
          .modify(_.statuses)
          .using(_.flatMap(v => Filter.pieces(Filter.Status.rawOf(v))).map(Filter.Status.lifted))
          .modify(_.goal)
          .using(_.map(v => Filter.Goal.lifted(Filter.Goal.rawOf(v).trim)).filter(v => Filter.Goal.rawOf(v).nonEmpty))

      private[catalogue] def isEmpty: Boolean =
        q.forall(v => Filter.Q.rawOf(v).trim.isEmpty) && tags.isEmpty && places.isEmpty &&
          title.forall(v => Filter.Title.rawOf(v).trim.isEmpty) && from.isEmpty && to.isEmpty && !sourced

    object Filter:
      private def pieces(raw: String): Vector[String] = raw.split(",").toVector.map(_.trim).filter(_.nonEmpty)

      type Author = Author.T
      object Author extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Author = carry(raw)
        private[catalogue] def rawOf(value: Author): String = unwrap(value)

      type Topic = Topic.T
      object Topic extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Topic = carry(raw)
        private[catalogue] def rawOf(value: Topic): String = unwrap(value)

      type Status = Status.T
      object Status extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Status = carry(raw)
        private[catalogue] def rawOf(value: Status): String = unwrap(value)

      type Goal = Goal.T
      object Goal extends Newtype[String, Pure]:
        private[catalogue] def lifted(raw: String): Goal = carry(raw)
        private[catalogue] def rawOf(value: Goal): String = unwrap(value)

      final case class Published(from: Option[Year] = None, to: Option[Year] = None) derives CanEqual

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
    case UnknownPlace(id: Place.Id)
    case UnknownEvent(id: Id)
    case DuplicateDating(citekey: Citekey)
    case DuplicateEdge(src: Id, dst: Id, kind: Edge.Kind)
    case DuplicateParticipant(actor: Participant.Actor, role: Participant.Role)
    case MalformedWikidata(raw: Malformed)
    case PartialPoint
    case GeometryAndPoint
    case MalformedArea(raw: Malformed)
    case UnknownCatalogue(id: Catalogue, known: Vector[Catalogue])
    case CatalogueUnavailable(id: Catalogue)

    def outcome: Outcome = this match
      case Missing(_)                 => Outcome.NotFound
      case UnknownStatus(_, _)        => Outcome.Usage
      case MalformedYear(_)           => Outcome.Usage
      case MalformedGeometry          => Outcome.Usage
      case UnknownScale(_, _)         => Outcome.Usage
      case AlreadyExists(_)           => Outcome.Conflict
      case Aliased(_, _)              => Outcome.Conflict
      case UnknownPlace(_)            => Outcome.Usage
      case UnknownEvent(_)            => Outcome.Usage
      case DuplicateDating(_)         => Outcome.Usage
      case DuplicateEdge(_, _, _)     => Outcome.Usage
      case DuplicateParticipant(_, _) => Outcome.Usage
      case MalformedWikidata(_)       => Outcome.Usage
      case PartialPoint               => Outcome.Usage
      case GeometryAndPoint           => Outcome.Usage
      case MalformedArea(_)           => Outcome.Usage
      case UnknownCatalogue(_, _)     => Outcome.NotFound
      case CatalogueUnavailable(_)    => Outcome.Unavailable

  trait SourceReferences:
    def renamed(from: Citekey, to: Citekey)(using WriteTx): Either[Problems, SourceReferences.Renamed]
    def referring(keys: Vector[Citekey])(using ReadTx): Either[Problems, SourceReferences.Referring]
    def deleting(keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit]

  object SourceReferences:
    type Rows = Rows.T
    object Rows extends Newtype[Int, Pure]:
      private[catalogue] def counted(raw: Int): Rows = carry(raw)

    type Shown = Shown.T
    object Shown extends Newtype[String, Pure]:
      private[catalogue] def of(raw: String): Shown = carry(raw)

    final case class Renamed(events: Rows, datings: Rows, edges: Rows, participants: Rows)

    final case class Named(id: Id, label: Label)

    final case class Linking(src: Id, kind: Edge.Kind, dst: Id):
      def shown: Shown = Shown.of(s"${Id.rawOf(src)} ${Edge.Kind.rawOf(kind)} ${Id.rawOf(dst)}")

    final case class Acting(event: Id, actor: Participant.Actor)

    final case class Referring(
        events: Vector[Named],
        edges: Vector[Linking],
        participants: Vector[Acting],
        datings: Rows
    )

    trait Kept:
      def restore(): Unit

    private[catalogue] def referringIn(state: CatalogueState, keys: Vector[Citekey]): Referring =
      val named = keys.toSet
      Referring(
        events = state.events.values.toVector
          .filter(_.citekey.exists(named.contains))
          .sortBy(event => Id.rawOf(event.id))
          .map(event => Named(event.id, event.label)),
        edges = state.eventEdges
          .filter(edge => named.contains(edge.citekey))
          .map(edge => Linking(src = edge.srcId, kind = edge.kind, dst = edge.dstId))
          .sortBy(edge => (Id.rawOf(edge.src), Edge.Kind.rawOf(edge.kind), Id.rawOf(edge.dst))),
        participants = state.eventParticipants
          .filter(_.citekey.exists(named.contains))
          .sortBy(found =>
            (Id.rawOf(found.eventId), Participant.Actor.rawOf(found.actor), Participant.Role.rawOf(found.role))
          )
          .map(found => Acting(found.eventId, found.actor)),
        datings = Rows.counted(state.eventDatings.count(dating => named.contains(dating.citekey)))
      )

    final class InMemory(state: SharedState[CatalogueState]) extends SourceReferences:
      def kept: Kept =
        val before = state.get()
        () => state.set(before)

      def renamed(from: Citekey, to: Citekey)(using WriteTx): Either[Problems, Renamed] =
        state.joined {
          @tailrec def attempt(): Renamed =
            val before: CatalogueState = state.get()
            val taken = before.eventDatings.filter(_.citekey == to).map(_.eventId).toSet
            val movedDating = (dating: Dating) => dating.citekey == from && !taken.contains(dating.eventId)
            val renamed = Renamed(
              events = Rows.counted(before.events.values.count(_.citekey.contains(from))),
              datings = Rows.counted(before.eventDatings.count(movedDating)),
              edges = Rows.counted(before.eventEdges.count(_.citekey == from)),
              participants = Rows.counted(before.eventParticipants.count(_.citekey.contains(from)))
            )
            val after = before
              .modify(_.events)
              .using(
                _.map((id, event) =>
                  id -> (if event.citekey.contains(from) then event.modify(_.citekey).setTo(Some(to)) else event)
                )
              )
              .modify(_.eventDatings)
              .using(_.map(dating => if movedDating(dating) then dating.modify(_.citekey).setTo(to) else dating))
              .modify(_.eventEdges)
              .using(_.map(edge => if edge.citekey == from then edge.modify(_.citekey).setTo(to) else edge))
              .modify(_.eventParticipants)
              .using(
                _.map(found => if found.citekey.contains(from) then found.modify(_.citekey).setTo(Some(to)) else found)
              )
            if CatalogueState.compareAndSet(state)(before = before, after = after) then renamed else attempt()
          Right(attempt())
        }

      def referring(keys: Vector[Citekey])(using ReadTx): Either[Problems, Referring] =
        Right(referringIn(state.get(), keys))

      def deleting(keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
        state.joined {
          val named = keys.toSet
          val _ =
            CatalogueState.updated(state)((kept: CatalogueState) =>
              kept.modify(_.eventDatings).using(_.filterNot(dating => named.contains(dating.citekey)))
            )
          Right(())
        }

  final class Referable(events: EventService, reading: Referable.Reading) extends IdentityReferable.Owner:
    def kind: Reference.Kind = Reference.Kind.Event

    def known(
        keys: Set[Reference.Key],
        uids: Set[EntityId[Record]]
    ): Either[Problems, IdentityReferable.Known] =
      reading.lent(knownWith(keys, uids))

    private def knownWith(keys: Set[Reference.Key], uids: Set[EntityId[Record]])(using
        Granted.CatalogueRead
    ): Either[Problems, IdentityReferable.Known] =
      val ids: Set[Event.Id] = keys.map(key => Event.Id.lift.carried(key))
      for
        labels <- events.known(ids, uids)
        aliases <- events.aliasMap
      yield IdentityReferable.Known(
        live = labels.map((id, labelled) =>
          Reference.Key.lift.carried(id) -> IdentityReferable.Kept(
            uid = labelled.uid,
            title = Reference.Label.lift.carried(labelled.label)
          )
        ),
        aliases =
          aliases.map((alias, current) => Reference.Key.lift.carried(alias) -> Reference.Key.lift.carried(current))
      )

  object Referable:
    trait Reading:
      def lent[A](work: Granted.CatalogueRead ?-> Either[Problems, A]): Either[Problems, A]
