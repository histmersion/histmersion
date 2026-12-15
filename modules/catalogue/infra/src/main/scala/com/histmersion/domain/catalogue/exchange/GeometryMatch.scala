package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.{Event, GeometryCodec}
import domain.catalogue.places.{Place, PlaceExchange}
import domain.catalogue.stored.exchange.GeometryHex
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.geometry.Ewkb
import util.data.exchange.{Bundle, Kind, MergeSettings}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{abs, hypot}

private[exchange] object GeometryMatch extends Newtype[Double, Pure]:
  def distance(one: Option[Place.Geometry], other: Option[Place.Geometry]): Either[Problems, T] =
    for
      left <- shape(one)
      right <- shape(other)
    yield carry(
      centroid(left)
        .zip(centroid(right))
        .fold(0.0)((a, b) =>
          hypot(Place.Lon.rawOf(a.lon) - Place.Lon.rawOf(b.lon), Place.Lat.rawOf(a.lat) - Place.Lat.rawOf(b.lat))
        )
    )

  def matches(
      one: Option[Place.Geometry],
      other: Option[Place.Geometry],
      settings: MergeSettings
  ): Either[Problems, PlaceExchange.Match] =
    for
      left <- shape(one)
      right <- shape(other)
      first <- geometry(one)
      second <- geometry(other)
    yield
      val matched = (left, right) match
        case (None, None) => true
        case (Some(a), Some(b))
            if a.kind == Event.Geometry.Shape.Kind.Point && b.kind == Event.Geometry.Shape.Kind.Point =>
          a.points.headOption
            .zip(b.points.headOption)
            .exists((from, to) =>
              unwrap(lift.carried(Event.FindingRef.Km.between(from = from, to = to))) <= unwrap(
                lift.carried(settings.placeWithinKm)
              )
            )
        case (Some(_), Some(_)) =>
          first
            .zip(second)
            .flatMap((a, b) => Ewkb.Geometry.overlap(one = a, other = b))
            .exists(value => unwrap(lift.carried(value)) >= unwrap(lift.carried(settings.placeOverlapAtLeast)))
        case (None, Some(_)) | (Some(_), None) => false
      if matched then PlaceExchange.Match.Same else PlaceExchange.Match.Different

  given Ordering[T] = Ordering.Double.TotalOrdering.on(unwrap)

  private def shape(value: Option[Place.Geometry]): Either[Problems, Option[Event.Geometry.Shape]] = value match
    case None        => Right(None)
    case Some(value) => GeometryCodec().parse(Event.Geometry.lift.carried(value)).map(Some(_))

  private def geometry(value: Option[Place.Geometry]): Either[Problems, Option[Ewkb.Geometry]] = value match
    case None        => Right(None)
    case Some(value) =>
      GeometryHex
        .of(value)
        .flatMap(hex =>
          Ewkb
            .read(Ewkb.Hex.lift.carried(hex))
            .map(Some(_))
            .toRight(
              NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Place.entry, Bundle.File.Lines(1)))
            )
        )

  private def centroid(value: Option[Event.Geometry.Shape]): Option[Place.Point] = value.flatMap { value =>
    val polygons = value.areas.flatMap { polygon =>
      polygon.indices.flatMap(index => ring(polygon(index), index)).toVector
    }
    val segments = value.lines.flatMap(
      _.sliding(2)
        .collect { case Vector(a, b) =>
          val ax = Place.Lon.rawOf(a.lon)
          val ay = Place.Lat.rawOf(a.lat)
          val bx = Place.Lon.rawOf(b.lon)
          val by = Place.Lat.rawOf(b.lat)
          (hypot(bx - ax, by - ay), (ax + bx) / 2.0, (ay + by) / 2.0)
        }
        .toVector
    )
    val weighted = if polygons.map(_._1).sum > 0.0 then polygons else segments
    val weight = weighted.map(_._1).sum
    if weight > 0.0 then
      Some(
        Place.Point(
          lat = Place.Lat.lifted(weighted.map((weight, _, y) => weight * y).sum / weight),
          lon = Place.Lon.lifted(weighted.map((weight, x, _) => weight * x).sum / weight)
        )
      )
    else
      val points = value.points ++ value.lines.flatten ++ value.areas.flatten.flatten
      Option.when(points.nonEmpty)(
        Place.Point(
          lat = Place.Lat.lifted(points.map(point => Place.Lat.rawOf(point.lat)).sum / points.size),
          lon = Place.Lon.lifted(points.map(point => Place.Lon.rawOf(point.lon)).sum / points.size)
        )
      )
  }

  private def ring(value: Vector[Place.Point], index: Int): Option[(Double, Double, Double)] =
    val edges = value
      .sliding(2)
      .collect { case Vector(a, b) =>
        val x = Place.Lon.rawOf(a.lon)
        val y = Place.Lat.rawOf(a.lat)
        val nx = Place.Lon.rawOf(b.lon)
        val ny = Place.Lat.rawOf(b.lat)
        val cross = x * ny - nx * y
        (cross, (x + nx) * cross, (y + ny) * cross)
      }
      .toVector
    val cross = edges.map(_._1).sum
    Option.when(cross != 0.0)(
      (
        abs(cross) * (if index == 0 then 1.0 else -1.0),
        edges.map(_._2).sum / (3.0 * cross),
        edges.map(_._3).sum / (3.0 * cross)
      )
    )
