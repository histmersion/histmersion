package com.histmersion
package util.basemap

import kernel.Newtype

import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.math.{abs, round}

object NaturalEarth:
  final case class Label(
      kind: Label.Kind,
      names: Vector[(Label.Language, Label.Name)],
      position: Label.Position,
      minimum: PmTiles.Zoom,
      maximum: Option[PmTiles.Zoom],
      lines: Vector[Vector[Label.Position]],
      elevation: Option[Label.Elevation]
  )

  object Label:
    final case class Position(longitude: Longitude, latitude: Latitude)

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[basemap] def rawOf(kind: Kind): String = unwrap(kind)
      private[basemap] def ofFeatureClass(raw: String): Option[Kind] =
        val name = raw.trim.toLowerCase(Locale.ROOT) match
          case "range/mtn"                   => Some("range")
          case "foothills"                   => Some("foothills")
          case "desert"                      => Some("desert")
          case "plateau"                     => Some("plateau")
          case "plain" | "lowland"           => Some("plain")
          case "basin"                       => Some("basin")
          case "depression"                  => Some("depression")
          case "valley" | "gorge"            => Some("valley")
          case "delta"                       => Some("delta")
          case "peninsula" | "pen/cape"      => Some("peninsula")
          case "isthmus"                     => Some("isthmus")
          case "coast"                       => Some("coast")
          case "wetlands"                    => Some("wetland")
          case "tundra" | "geoarea"          => Some("region")
          case "continent"                   => Some("continent")
          case "island group"                => Some("island_group")
          case "island"                      => Some("island")
          case "lake" | "alkaline lake"      => Some("lake")
          case "mountain" | "spot elevation" => Some("peak")
          case "pass"                        => Some("pass")
          case "cape"                        => Some("cape")
          case "waterfall"                   => Some("waterfall")
          case "river"                       => Some("river")
          case _                             => None
        name.map(carry)

    type Language = Language.T
    object Language extends Newtype[String, Pure]:
      private[basemap] def rawOf(language: Language): String = unwrap(language)
      private[basemap] def read(raw: String): Language = carry(raw)

    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[basemap] def rawOf(name: Name): String = unwrap(name)
      private[basemap] def read(raw: String): Name = carry(raw)

    type Longitude = Longitude.T
    object Longitude extends Newtype[Double, Pure]:
      private[basemap] def rawOf(longitude: Longitude): Double = unwrap(longitude)
      private[basemap] def at(raw: Double): Longitude = carry(raw)

    type Latitude = Latitude.T
    object Latitude extends Newtype[Double, Pure]:
      private[basemap] def rawOf(latitude: Latitude): Double = unwrap(latitude)
      private[basemap] def at(raw: Double): Latitude = carry(raw)

    type Elevation = Elevation.T
    object Elevation extends Newtype[Long, Pure]:
      private[basemap] def rawOf(elevation: Elevation): Long = unwrap(elevation)
      private[basemap] def metres(raw: Long): Elevation = carry(raw)

  type FeatureLimit = FeatureLimit.T
  object FeatureLimit extends Newtype[Int, Pure]:
    private[basemap] def rawOf(limit: FeatureLimit): Int = unwrap(limit)

  final private case class Point(x: Double, y: Double):
    def position: Label.Position = Label.Position(Label.Longitude.at(x), Label.Latitude.at(y))

  private def property(properties: JsonObject, key: String): Option[Json] =
    properties(key).orElse(properties(key.toUpperCase(Locale.ROOT))).filterNot(_.isNull)

  private def text(properties: JsonObject, key: String): Option[String] =
    property(properties, key)
      .flatMap(value => value.asString.orElse(value.asNumber.map(_.toString)))
      .map(_.trim)
      .filter(_.nonEmpty)

  private def number(properties: JsonObject, key: String): Option[Double] =
    property(properties, key)
      .flatMap(value => value.asNumber.flatMap(_.toDouble).orElse(value.asString.flatMap(_.trim.toDoubleOption)))
      .filter(_.isFinite)

  private def names(properties: JsonObject): Option[Vector[(Label.Language, Label.Name)]] =
    val local = text(properties, "name").map(name => Label.Language("name") -> Label.Name.read(name)).toVector
    val translated = properties.keys.toVector.map(_.toLowerCase(Locale.ROOT)).distinct.sorted.flatMap { key =>
      val language = key.stripPrefix("name_")
      if key.startsWith("name_") && language.matches("[a-z]{2,3}") then
        val code = language match
          case "zh"  => "zh-Hans"
          case "zht" => "zh-Hant"
          case other => other
        text(properties, key).map(name => Label.Language.read("name:" + code) -> Label.Name.read(name))
      else None
    }
    val all = local ++ translated
    Option.when(
      all.exists((language, _) => language == Label.Language("name") || language == Label.Language("name:en"))
    )(all)

  private def point(value: Json): Option[Point] =
    for
      coordinates <- value.asArray
      x <- coordinates.lift(0).flatMap(_.asNumber).flatMap(_.toDouble).filter(_.isFinite)
      y <- coordinates.lift(1).flatMap(_.asNumber).flatMap(_.toDouble).filter(_.isFinite)
    yield Point(x = x, y = y)

  private def ring(value: Json): Vector[Point] = value.asArray.toVector.flatten.flatMap(point)

  private def signedArea(points: Vector[Point]): Double =
    var sum = 0.0
    var index = 0
    while index < points.size do
      val start = points(index)
      val end = points((index + 1) % points.size)
      sum += start.x * end.y - end.x * start.y
      index += 1
    sum / 2.0

  private def inside(points: Vector[Point], candidate: Point): Boolean =
    var crossings = 0
    var index = 0
    while index < points.size do
      val start = points(index)
      val end = points((index + 1) % points.size)
      if (start.y > candidate.y) != (end.y > candidate.y) &&
        candidate.x < (end.x - start.x) * (candidate.y - start.y) / (end.y - start.y) + start.x
      then crossings += 1
      index += 1
    crossings % 2 == 1

  private def polygonPosition(polygons: Vector[Vector[Point]]): Option[Point] =
    polygons.filter(_.size >= 3).maxByOption(points => abs(signedArea(points))).flatMap { points =>
      val area = signedArea(points)
      var weightedX = 0.0
      var weightedY = 0.0
      var index = 0
      while index < points.size do
        val start = points(index)
        val end = points((index + 1) % points.size)
        val weight = start.x * end.y - end.x * start.y
        weightedX += (start.x + end.x) * weight
        weightedY += (start.y + end.y) * weight
        index += 1
      val centre =
        if area == 0.0 then Point(points.map(_.x).sum / points.size, points.map(_.y).sum / points.size)
        else Point(weightedX / (6.0 * area), weightedY / (6.0 * area))
      if inside(points, centre) then Some(centre)
      else
        val intersections = points.indices.flatMap { at =>
          val start = points(at)
          val end = points((at + 1) % points.size)
          Option.when((start.y > centre.y) != (end.y > centre.y))(
            start.x + (end.x - start.x) * (centre.y - start.y) / (end.y - start.y)
          )
        }.sorted
        intersections
          .grouped(2)
          .collect { case Seq(start, end) => (start, end) }
          .maxByOption((start, end) => end - start)
          .map((start, end) => Point((start + end) / 2.0, y = centre.y))
          .orElse(points.headOption)
    }

  private def label(feature: Json): Option[Label] =
    for
      properties <- feature.asObject.flatMap(_("properties")).flatMap(_.asObject)
      kind <- text(properties, "featurecla").flatMap(Label.Kind.ofFeatureClass)
      translated <- names(properties)
      geometry <- feature.asObject.flatMap(_("geometry")).flatMap(_.asObject)
      shape <- geometry("type").flatMap(_.asString)
      coordinates <- geometry("coordinates")
      placed <- shape match
        case "Point"   => point(coordinates).map(position => position -> Vector.empty[Vector[Point]])
        case "Polygon" =>
          polygonPosition(coordinates.asArray.flatMap(_.headOption).map(ring).toVector)
            .map(position => position -> Vector.empty[Vector[Point]])
        case "MultiPolygon" =>
          val polygons = coordinates.asArray.toVector.flatten.flatMap(_.asArray.flatMap(_.headOption).map(ring))
          polygonPosition(polygons).map(position => position -> Vector.empty[Vector[Point]])
        case "LineString" =>
          val points = ring(coordinates)
          Option.when(points.size >= 2)(points(points.size / 2) -> Vector(points))
        case "MultiLineString" =>
          val lines = coordinates.asArray.toVector.flatten.map(ring).filter(_.size >= 2)
          lines.maxByOption(_.size).map(longest => longest(longest.size / 2) -> lines)
        case _ => None
    yield
      val minimum = number(properties, "min_label")
        .orElse(number(properties, "min_zoom"))
        .orElse(number(properties, "scalerank").map(_ + 1.0))
        .map(value => round(value).toInt.max(0))
        .getOrElse(6)
      Label(
        kind = kind,
        names = translated,
        position = placed._1.position,
        minimum = PmTiles.Zoom.lifted(minimum),
        maximum = number(properties, "max_label").map(value => PmTiles.Zoom.lifted(round(value).toInt)),
        lines = if kind == Label.Kind("river") then placed._2.map(_.map(_.position)) else Vector.empty,
        elevation = number(properties, "elevation")
          .filter(_ => kind == Label.Kind("peak"))
          .map(value => Label.Elevation.metres(round(value)))
      )

  def parse(file: Basemap.Text, document: Json, maximum: FeatureLimit): Either[Basemap.Problem, Vector[Label]] =
    document.asObject.flatMap(_("features")).flatMap(_.asArray) match
      case None =>
        Left(
          Basemap.Problem
            .UnreadablePath(at = file, damage = Basemap.Text("the document is not a GeoJSON FeatureCollection"))
        )
      case Some(features) if features.size > FeatureLimit.rawOf(maximum).max(0) =>
        Left(
          Basemap.Problem.UnreadablePath(at = file, damage = Basemap.Text("the document exceeds its feature budget"))
        )
      case Some(features) => Right(features.flatMap(label))

  private[basemap] def within(label: Label, region: PmTilesExtract.Region): Boolean =
    def contains(position: Label.Position): Boolean =
      val x = Label.Longitude.rawOf(position.longitude)
      val y = Label.Latitude.rawOf(position.latitude)
      x >= PmTiles.Header.E7.rawOf(region.west) - 1.0 && x <= PmTiles.Header.E7.rawOf(region.east) + 1.0 &&
      y >= PmTiles.Header.E7.rawOf(region.south) - 1.0 && y <= PmTiles.Header.E7.rawOf(region.north) + 1.0
    if label.lines.isEmpty then contains(label.position)
    else label.lines.exists(_.exists(contains))
