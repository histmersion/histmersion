package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{FindingPlaces, Place}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.math.{BigDecimal as JavaDecimal, RoundingMode}

import scala.math.{abs, asin, cos, min, pow, sin, sqrt, toRadians}

object FindingCheck:
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Citekey = carry(raw)
    private[catalogue] def rawOf(value: Citekey): String = unwrap(value)
    private[gazetteer] def of(finding: FindingPlaces.Finding.Id): Citekey =
      carry(FindingPlaces.Finding.Id.rawOf(finding).takeWhile(_ != '#'))

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Name = carry(raw.trim)
    private[catalogue] def rawOf(value: Name): String = unwrap(value)
    private[gazetteer] def asked(name: Name): Geocode.Attempt.Name = Geocode.Attempt.Name.lifted(unwrap(name))
    private[gazetteer] def resolved(asked: Geocode.Resolution.Asked): Name =
      carry(Geocode.Resolution.Asked.rawOf(asked))

  type Km = Km.T
  object Km extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): Km = carry(raw)
    private[catalogue] def rawOf(value: Km): Double = unwrap(value)
    extension (km: Km) private[catalogue] def exceeds(limit: Km): Boolean = unwrap(km) > unwrap(limit)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Count = carry(raw)
    private[catalogue] def rawOf(value: Count): Int = unwrap(value)
    def none: Count = carry(0)

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    private[catalogue] def rawOf(value: Detail): String = unwrap(value)
    private[gazetteer] def lifted(raw: String): Detail = carry(raw)

  def regeocoded(moved: Count): Detail =
    Detail.lifted(s"finding-geocode: ${Count.rawOf(moved)} finding(s) moved to the place the current geocoder chooses")

  def placed(placed: Count): Detail =
    Detail.lifted(s"finding-unplaced: ${Count.rawOf(placed)} finding(s) given the point of the place they name")

  final case class Settings(
      placeholderMin: Geocode.PlaceholderMin,
      repairKm: Km,
      tolerance: GazetteerService.ToleranceKm
  )

  final case class Located(
      finding: FindingPlaces.Finding.Id,
      citekey: Citekey,
      name: Name,
      stored: Option[Name],
      point: Place.Point,
      period: Option[Place.Period]
  )

  final case class Named(
      finding: FindingPlaces.Finding.Id,
      citekey: Citekey,
      name: Name,
      period: Option[Place.Period]
  )

  final case class Placeholder(
      finding: FindingPlaces.Finding.Id,
      citekey: Citekey,
      name: Option[Name],
      point: Place.Point,
      period: Option[Place.Period]
  ):
    def detail: Detail =
      val id = FindingPlaces.Finding.Id.rawOf(finding)
      val at = s"${fixed(Place.Lat.rawOf(point.lat), 4)} N ${fixed(Place.Lon.rawOf(point.lon), 4)} E"
      Detail.lifted(
        name.fold(s"$id: no place name, placeholder point at $at")(asked =>
          s"$id: '${Name.rawOf(asked)}' names no gazetteer place; placeholder point at $at"
        )
      )

  final case class Move(located: Located, to: Geocode.Resolution):
    def km: Km = distance(from = located.point, to = Place.Point(lat = to.lat, lon = to.lon))

    def asked: Name = Name.resolved(to.asked)

    private[catalogue] def worthMoving(repairKm: Km): Boolean = km.exceeds(repairKm)

    def detail: Detail =
      val stored = located.stored.filter(_ != asked).fold("")(name => s" (stored as '${Name.rawOf(name)}')")
      val from = s"${fixed(Place.Lat.rawOf(located.point.lat), 2)} N ${fixed(Place.Lon.rawOf(located.point.lon), 2)} E"
      Detail.lifted(
        s"${FindingPlaces.Finding.Id.rawOf(located.finding)}: '${Name.rawOf(asked)}'$stored at $from → ${target(to)}, " +
          s"${fixed(Km.rawOf(km), 0)} km${approximation(to)}"
      )

  final case class Placement(named: Named, to: Geocode.Resolution):
    def detail: Detail =
      Detail.lifted(
        s"${FindingPlaces.Finding.Id.rawOf(named.finding)}: '${Name.rawOf(named.name)}' → ${target(to)}" +
          approximation(to)
      )

  private def target(to: Geocode.Resolution): String =
    s"${Place.Label.rawOf(to.label)} [${Place.Id.rawOf(to.placeId)}] at " +
      s"${fixed(Place.Lat.rawOf(to.lat), 2)} N ${fixed(Place.Lon.rawOf(to.lon), 2)} E"

  private def approximation(to: Geocode.Resolution): String =
    if to.approximate.isEmpty then ""
    else s" (approximate: ${to.approximate.map(a => Geocode.Description.rawOf(a.describe)).mkString("; ")})"

  private[gazetteer] def fixed(value: Double, places: Int): String =
    JavaDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).toPlainString

  def distance(from: Place.Point, to: Place.Point): Km =
    val earthKm = 6371.0
    val fromLat = Place.Lat.rawOf(from.lat)
    val toLat = Place.Lat.rawOf(to.lat)
    val dLat = toRadians(toLat - fromLat)
    val dLon = toRadians(Place.Lon.rawOf(to.lon) - Place.Lon.rawOf(from.lon))
    val a = pow(sin(dLat / 2), 2) + cos(toRadians(fromLat)) * cos(toRadians(toLat)) * pow(sin(dLon / 2), 2)
    Km.lifted(2 * earthKm * asin(min(1.0, sqrt(a))))

  private[catalogue] def gridCentre(point: Place.Point): Boolean =
    def micro(degrees: Double): JavaDecimal = JavaDecimal.valueOf(degrees).setScale(6, RoundingMode.HALF_UP)
    def centred(cell: JavaDecimal)(value: JavaDecimal): Boolean =
      val rest = value.remainder(cell)
      val positive = if rest.signum < 0 then rest.add(cell) else rest
      positive.compareTo(cell.divide(JavaDecimal.valueOf(2L))) == 0
    val x = micro(Place.Lon.rawOf(point.lon))
    val y = micro(Place.Lat.rawOf(point.lat))
    Vector("5", "1", "0.5").map(JavaDecimal(_)).exists(cell => centred(cell)(x) && centred(cell)(y))

  private[catalogue] def sameSpot(one: Place.Point, other: Place.Point): Boolean =
    abs(Place.Lon.rawOf(one.lon) - Place.Lon.rawOf(other.lon)) < 1e-7 &&
      abs(Place.Lat.rawOf(one.lat) - Place.Lat.rawOf(other.lat)) < 1e-7
