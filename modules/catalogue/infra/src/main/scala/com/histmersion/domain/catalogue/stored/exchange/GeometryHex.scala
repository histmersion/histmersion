package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.places.Place
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.geometry.Ewkb
import util.data.exchange.{Bundle, Kind}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import scala.util.Try

type GeometryHex = GeometryHex.T
object GeometryHex extends Newtype[String, Pure] with Place.Geometry.Equality:
  private def invalid: Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Place.entry, Bundle.File.Lines(1)))

  def same(one: Option[Place.Geometry], other: Option[Place.Geometry]): Either[Problems, Boolean] =
    (one, other) match
      case (Some(first), Some(second)) => for a <- of(first); b <- of(second) yield a == b
      case _                           => Right(one.isEmpty && other.isEmpty)

  def of(geometry: Place.Geometry): Either[Problems, GeometryHex] =
    Try(readFromString[Json](Place.Geometry.rawOf(geometry))).toOption
      .flatMap(encoded)
      .flatMap(Ewkb.write)
      .map(hex => carry(Ewkb.Hex.text(hex)))
      .toRight(invalid)

  def geometry(value: GeometryHex): Either[Problems, Place.Geometry] =
    Ewkb
      .read(Ewkb.Hex.lift.carried(value))
      .map(decoded)
      .map(json => Place.Geometry.lifted(writeToString(json)))
      .toRight(invalid)

  private def collected[A](value: Json)(encode: Json => Option[A]): Option[Vector[A]] =
    value.asArray.flatMap { values =>
      val encoded = values.map(encode)
      Option.when(encoded.forall(_.nonEmpty))(encoded.flatten)
    }

  private def position(value: Json): Option[Ewkb.Position] =
    value.asArray.filter(_.size == 2).flatMap { values =>
      for
        x <- values(0).asNumber.flatMap(_.toDouble).filter(_.isFinite)
        y <- values(1).asNumber.flatMap(_.toDouble).filter(_.isFinite)
      yield Ewkb.Position(x = Ewkb.Coordinate.of(x), y = Ewkb.Coordinate.of(y))
    }

  private def encoded(value: Json): Option[Ewkb.Geometry] =
    value.asObject.flatMap { fields =>
      fields("type").flatMap(_.asString).flatMap {
        case "Point"      => fields("coordinates").flatMap(position).map(Ewkb.Geometry.Point(_))
        case "LineString" => fields("coordinates").flatMap(collected(_)(position)).map(Ewkb.Geometry.LineString(_))
        case "Polygon"    =>
          fields("coordinates").flatMap(collected(_)(collected(_)(position))).map(Ewkb.Geometry.Polygon(_))
        case "MultiPoint"      => fields("coordinates").flatMap(collected(_)(position)).map(Ewkb.Geometry.MultiPoint(_))
        case "MultiLineString" =>
          fields("coordinates").flatMap(collected(_)(collected(_)(position))).map(Ewkb.Geometry.MultiLineString(_))
        case "MultiPolygon" =>
          fields("coordinates")
            .flatMap(collected(_)(collected(_)(collected(_)(position))))
            .map(Ewkb.Geometry.MultiPolygon(_))
        case "GeometryCollection" =>
          fields("geometries").flatMap(collected(_)(encoded)).map(Ewkb.Geometry.Collection(_))
        case _ => None
      }
    }

  private def decoded(value: Ewkb.Geometry): Json =
    def coordinate(value: Ewkb.Coordinate): Json =
      Json.fromBigDecimal(BigDecimal(BigDecimal(Ewkb.Coordinate.number(value)).bigDecimal.stripTrailingZeros))
    def position(value: Ewkb.Position): Json =
      Json.arr(
        coordinate(value.x),
        coordinate(value.y)
      )
    def sequence[A](values: Vector[A])(encode: A => Json): Json = Json.fromValues(values.map(encode))
    val (kind, body) = value match
      case Ewkb.Geometry.Point(value)            => "Point" -> position(value)
      case Ewkb.Geometry.LineString(values)      => "LineString" -> sequence(values)(position)
      case Ewkb.Geometry.Polygon(values)         => "Polygon" -> sequence(values)(sequence(_)(position))
      case Ewkb.Geometry.MultiPoint(values)      => "MultiPoint" -> sequence(values)(position)
      case Ewkb.Geometry.MultiLineString(values) => "MultiLineString" -> sequence(values)(sequence(_)(position))
      case Ewkb.Geometry.MultiPolygon(values) => "MultiPolygon" -> sequence(values)(sequence(_)(sequence(_)(position)))
      case Ewkb.Geometry.Collection(values)   => "GeometryCollection" -> sequence(values)(decoded)
    Json.obj(
      "type" -> Json.fromString(kind),
      (if kind == "GeometryCollection" then "geometries" else "coordinates") -> body
    )
