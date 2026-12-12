package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.util.Try

final class GeometryCodec extends Event.Geometry.Codec:
  def fromWkt(document: GeometryCodec.Wkt): Either[Problems, Event.Geometry] =
    val tokens = GeometryCodec.Wkt
      .rawOf(document)
      .trim
      .replace("(", " ( ")
      .replace(")", " ) ")
      .replace(",", " , ")
      .split("\\s+")
      .toList
    wktGeometry(tokens)
      .collect { case (json, Nil) => Event.Geometry.lifted(writeToString(json)) }
      .toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))

  private def wktGeometry(tokens: List[String]): Option[(Json, List[String])] = tokens match
    case kind :: tail =>
      val rest = tail match
        case ("Z" | "M" | "ZM") :: after => after
        case _                           => tail
      val upper = kind.toUpperCase(Locale.ROOT)
      val name = upper match
        case "POINT"              => Some("Point")
        case "MULTIPOINT"         => Some("MultiPoint")
        case "LINESTRING"         => Some("LineString")
        case "MULTILINESTRING"    => Some("MultiLineString")
        case "POLYGON"            => Some("Polygon")
        case "MULTIPOLYGON"       => Some("MultiPolygon")
        case "GEOMETRYCOLLECTION" => Some("GeometryCollection")
        case _                    => None
      name.flatMap { label =>
        val body = rest match
          case "EMPTY" :: after => Some((Vector.empty[Json], after))
          case _                => wktGroup(rest, collection = upper == "GEOMETRYCOLLECTION")
        body.flatMap { (values, after) =>
          val coordinates = if upper == "POINT" then Some(values.headOption.getOrElse(Json.arr()))
          else
            Some(Json.fromValues(if upper == "MULTIPOINT" && rest.drop(1).headOption.contains("(") then
              values.flatMap(_.asArray.toVector.flatten)
            else values))
          if upper == "GEOMETRYCOLLECTION" then
            Some((Json.obj("type" -> Json.fromString(label), "geometries" -> Json.fromValues(values)), after))
          else coordinates.map(value => (Json.obj("type" -> Json.fromString(label), "coordinates" -> value), after))
        }
      }
    case Nil => None

  private def wktGroup(tokens: List[String], collection: Boolean): Option[(Vector[Json], List[String])] = tokens match
    case "(" :: rest =>
      val values = Vector.newBuilder[Json]
      var remaining = rest
      var valid = true
      while valid && remaining.nonEmpty && !remaining.headOption.contains(")") do
        val next = if collection then wktGeometry(remaining)
        else
          remaining match
            case "(" :: _ =>
              wktGroup(remaining, collection = false) match
                case Some((parts, after)) => Some((Json.fromValues(parts), after))
                case None                 => None
            case _ =>
              val (numbers, after) = remaining.span(token => token != "," && token != ")")
              val parsed = numbers.map(number => Try(BigDecimal(number)).toOption)
              Option.when(parsed.nonEmpty && parsed.forall(_.isDefined))(
                (Json.fromValues(parsed.flatten.map(Json.fromBigDecimal)), after)
              )
        next match
          case Some((value, after)) =>
            val _ = values += value
            remaining = after match
              case "," :: tail => tail
              case _           => after
          case None => valid = false
      remaining match
        case ")" :: after if valid => Some((values.result(), after))
        case _                     => None
    case _ => None

  def point(at: Place.Point): Event.Geometry =
    Event.Geometry.lifted(
      writeToString(
        Json.obj(
          "type" -> Json.fromString("Point"),
          "coordinates" -> Json.fromValues(
            Vector(
              Json.fromBigDecimal(BigDecimal(Place.Lon.rawOf(at.lon))),
              Json.fromBigDecimal(BigDecimal(Place.Lat.rawOf(at.lat)))
            )
          )
        )
      )
    )

  def parse(document: Event.Geometry): Either[Problems, Event.Geometry.Shape] =
    Try(readFromString[Json](Event.Geometry.rawOf(document))).toOption
      .flatMap(shape)
      .toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))

  def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance): Either[Problems, Event.Geo.Outline] =
    for
      parsed <- parse(document)
      ifArea <- Option.when(parsed.hasOutline)(parsed).toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))
      json <- Try(readFromString[Json](Event.Geometry.rawOf(document))).toOption
        .toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))
      fields <- json.asObject.toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))
      coordinates <- fields("coordinates")
        .flatMap(_.asArray)
        .toRight(NonEmptyVector.one(Event.Problem.MalformedGeometry))
    yield
      val indices: Vector[Vector[Vector[Int]]] = OutlineSimplification.indices(ifArea, tolerance)
      val areas: Vector[Json] =
        if parsed.kind == Event.Geometry.Shape.Kind.Polygon then Vector(Json.fromValues(coordinates)) else coordinates
      def rounded(position: Json): Json = Json.fromValues(position.asArray.toVector.flatten.map { ordinate =>
        ordinate.asNumber
          .flatMap(_.toBigDecimal)
          .fold(ordinate)(number =>
            Json.fromBigDecimal(
              BigDecimal(
                number.setScale(4, BigDecimal.RoundingMode.HALF_UP).bigDecimal.stripTrailingZeros.toPlainString
              )
            )
          )
      })
      val simplified: Vector[Json] = indices.indices.toVector.map { areaIndex =>
        val source: Vector[Json] = areas(areaIndex).asArray.getOrElse(Vector.empty)
        Json.fromValues(indices(areaIndex).indices.map { ringIndex =>
          val positions: Vector[Json] = source(ringIndex).asArray.getOrElse(Vector.empty)
          Json.fromValues(indices(areaIndex)(ringIndex).map(index => rounded(positions(index))))
        })
      }
      val coordinatesJson = if parsed.kind == Event.Geometry.Shape.Kind.Polygon then
        simplified.headOption.getOrElse(Json.arr())
      else Json.fromValues(simplified)
      Event.Geo.Outline.lifted(
        writeToString(
          Json.obj(
            "type" -> Json.fromString(if parsed.kind == Event.Geometry.Shape.Kind.Polygon then "Polygon"
            else "MultiPolygon"),
            "coordinates" -> coordinatesJson
          )
        )
      )

  private def collected[A, B](values: Vector[A])(read: A => Option[B]): Option[Vector[B]] =
    val found = values.map(read)
    Option.when(found.forall(_.isDefined))(found.flatMap(_.toVector))

  private def position(value: Json): Option[Place.Point] =
    for
      coordinates <- value.asArray
      if coordinates.drop(2).forall(_.asNumber.flatMap(_.toDouble).exists(_.isFinite))
      x <- coordinates.lift(0).flatMap(_.asNumber).flatMap(_.toDouble).filter(_.isFinite)
      y <- coordinates.lift(1).flatMap(_.asNumber).flatMap(_.toDouble).filter(_.isFinite)
    yield Place.Point(lat = Place.Lat.lifted(y), lon = Place.Lon.lifted(x))

  private def positions(value: Json): Option[Vector[Place.Point]] =
    value.asArray.flatMap(values => collected(values)(position))

  private def line(value: Json): Option[Vector[Place.Point]] =
    positions(value).filter(points => points.isEmpty || points.size >= 2)

  private def ring(value: Json): Option[Vector[Place.Point]] =
    positions(value).filter(points =>
      points.isEmpty || (points.size >= 4 &&
        points.headOption
          .zip(points.lastOption)
          .exists((first, last) => first.lat == last.lat && first.lon == last.lon))
    )

  private def polygon(value: Json): Option[Vector[Vector[Place.Point]]] =
    value.asArray.flatMap(values => collected(values)(ring))

  private def shape(value: Json): Option[Event.Geometry.Shape] =
    value.asObject.flatMap { fields =>
      fields("type").flatMap(_.asString).flatMap {
        case "Point" =>
          fields("coordinates")
            .flatMap(position)
            .map(point => Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.Point, points = Vector(point)))
        case "MultiPoint" =>
          fields("coordinates")
            .flatMap(positions)
            .map(points => Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.MultiPoint, points = points))
        case "LineString" =>
          fields("coordinates")
            .flatMap(line)
            .map(points =>
              Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.Line, lines = Vector[Vector[Place.Point]](points))
            )
        case "MultiLineString" =>
          fields("coordinates")
            .flatMap(_.asArray)
            .flatMap(values => collected(values)(line))
            .map(lines => Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.MultiLine, lines = lines))
        case "Polygon" =>
          fields("coordinates")
            .flatMap(polygon)
            .map(rings =>
              Event.Geometry
                .Shape(kind = Event.Geometry.Shape.Kind.Polygon, areas = Vector[Vector[Vector[Place.Point]]](rings))
            )
        case "MultiPolygon" =>
          fields("coordinates")
            .flatMap(_.asArray)
            .flatMap(values => collected(values)(polygon))
            .map(areas => Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.MultiPolygon, areas = areas))
        case "GeometryCollection" =>
          fields("geometries").flatMap(_.asArray).flatMap(values => collected(values)(shape)).map { shapes =>
            Event.Geometry.Shape(
              kind = Event.Geometry.Shape.Kind.Collection,
              points = shapes.flatMap(_.points),
              lines = shapes.flatMap(_.lines),
              areas = shapes.flatMap(_.areas)
            )
          }
        case _ => None
      }
    }

object GeometryCodec:
  type Wkt = Wkt.T
  object Wkt extends Newtype[String, Pure]:
    private[events] def rawOf(value: Wkt): String = unwrap(value)
