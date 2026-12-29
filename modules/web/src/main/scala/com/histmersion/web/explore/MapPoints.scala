package com.histmersion
package web.explore

import api.catalogue.events.Event
import api.kernel.time.Year
import api.library.search.{Search, Spot}
import api.media.pictures.Picture
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.kernel.map.{JsValue, Latitude, Longitude, Position}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class MapPoints(kind: PointLayers.Kind, at: Position, properties: JsValue) derives CanEqual:
  def dated(span: Regions): Boolean = MapPoints.dated(properties, span)

  def key: MapPoints.Key = MapPoints.Key.of(kind, at, properties)

  def feature: JsValue = JsValue.record(
    "type" -> JsValue.Text("Feature"),
    "geometry" -> JsValue.record(
      "type" -> JsValue.Text("Point"),
      "coordinates" -> JsValue.listed(JsValue.Number(at.longitude.inDegrees), JsValue.Number(at.latitude.inDegrees))
    ),
    "properties" -> properties.updated("pointKind", JsValue.Text(kind.wire)).updated("pointKey", JsValue.Text(key.text))
  )

object MapPoints:
  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    def of(kind: PointLayers.Kind, at: Position, properties: JsValue): Key =
      val fallback =
        s"${at.latitude.inDegrees},${at.longitude.inDegrees}:${Vector("citekey", "claim", "periodStart", "periodEnd").map(properties.field).mkString(":")}"
      carry(
        s"${kind.wire}:${properties.field("id").asText.orElse(properties.field("uid").asText).orElse(properties.field("k").asText).getOrElse(fallback)}"
      )
    def page(offset: Search.Count, index: Int): Key = carry(s"${summon[DomValue[Search.Count]].write(offset)}:$index")
    def read(text: String): Key = carry(text)
    extension (key: Key) def text: String = unwrap(key)

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    val zero: Count = Count(0L)
    def of(points: Vector[MapPoints]): Count = carry(points.map(_.weight).sum)
    extension (count: Count) def number: Long = unwrap(count)

  private def text[T](value: T)(using dom: DomValue[T]): JsValue = JsValue.Text(dom.write(value))
  private def optional[T](value: Option[T])(using dom: DomValue[T]): JsValue = value.fold(JsValue.Absent)(text)
  private def date(value: Option[Year]): JsValue =
    value.fold(JsValue.Absent)(year => JsValue.Number(Regions.Signed.of(year)))

  def finding(spot: Spot): Option[MapPoints] =
    for
      latitude <- spot.lat
      longitude <- spot.lon
    yield MapPoints(
      PointLayers.Kind.Findings,
      Position(Latitude.lift.carried(latitude), Longitude.lift.carried(longitude)),
      JsValue.record(
        "citekey" -> text(spot.citekey),
        "label" -> text(spot.title),
        "claim" -> text(spot.claim),
        "periodStart" -> date(spot.periodStart),
        "periodEnd" -> date(spot.periodEnd),
        "confidence" -> spot.confidence.fold(JsValue.Absent)(level => JsValue.Text(Certainty.wire(level))),
        "sourceKind" -> JsValue.Text(spot.sourceKind.fold("unknown")(_.toString.toLowerCase(Locale.ROOT)))
      )
    )

  def event(event: Event.Geo): MapPoints = MapPoints(
    PointLayers.Kind.Events,
    Position(Latitude.lift.carried(event.lat), Longitude.lift.carried(event.lon)),
    JsValue.record(
      "id" -> text(event.id),
      "label" -> text(event.label),
      "kind" -> text(event.kind),
      "tier" -> text(event.tier),
      "precision" -> text(event.precision),
      "periodStart" -> date(event.timeSpan.notBefore.orElse(event.timeSpan.beginBy)),
      "periodEnd" -> date(event.timeSpan.notAfter.orElse(event.timeSpan.endFrom))
    )
  )

  def picture(picture: Picture.Geo): MapPoints = MapPoints(
    PointLayers.Kind.Pictures,
    Position(Latitude.lift.carried(picture.lat), Longitude.lift.carried(picture.lon)),
    JsValue.record(
      "uid" -> text(picture.uid),
      "label" -> text(picture.assetName),
      "assetName" -> text(picture.assetName),
      "citekey" -> optional(picture.citekey),
      "kind" -> picture.kind.fold(JsValue.Absent)(kind => JsValue.Text(kind.toString.toLowerCase(Locale.ROOT))),
      "periodStart" -> date(picture.periodStart),
      "periodEnd" -> date(picture.periodEnd),
      "caption" -> optional(picture.caption),
      "provider" -> optional(picture.provider),
      "license" -> optional(picture.license),
      "credit" -> optional(picture.credit),
      "thumbUrl" -> optional(picture.thumbUrl),
      "fileUrl" -> optional(picture.fileUrl),
      "sourceUrl" -> optional(picture.sourceUrl),
      "licenseUrl" -> optional(picture.licenseUrl),
      "author" -> optional(picture.author)
    )
  )

  def rendered(kind: PointLayers.Kind, feature: JsValue): Option[MapPoints] =
    val properties = normalized(feature.field("properties"))
    feature.field("geometry").field("coordinates").elements match
      case Vector(JsValue.Number(lon), JsValue.Number(lat))
          if lat.isFinite && lon.isFinite && lat >= -90 && lat <= 90 =>
        Some(MapPoints(kind, Position.degrees(latitude = lat, longitude = lon).wrapped, properties))
      case _ => None

  private def normalized(properties: JsValue): JsValue =
    def endpoint(names: Vector[String]): JsValue = names
      .flatMap(name => properties.field(name).asNumber)
      .filter(_.isFinite)
      .headOption
      .fold(JsValue.Absent)(JsValue.Number(_))
    properties
      .updated("periodStart", endpoint(Vector("periodStart", "notBefore", "beginBy", "lo")))
      .updated("periodEnd", endpoint(Vector("periodEnd", "notAfter", "endFrom", "hi")))

  def dated(properties: JsValue, span: Regions): Boolean =
    val start = properties
      .field("periodStart")
      .asNumber
      .orElse(properties.field("notBefore").asNumber)
      .orElse(properties.field("beginBy").asNumber)
    val end = properties
      .field("periodEnd")
      .asNumber
      .orElse(properties.field("notAfter").asNumber)
      .orElse(properties.field("endFrom").asNumber)
    val cell = properties.field("n").asNumber.exists(_ > 1)
    if cell then
      properties.field("u").asNumber.forall(_ == 0) &&
      properties.field("lo").asNumber.zip(properties.field("hi").asNumber).exists { (lo, hi) =>
        lo.isFinite && hi.isFinite && lo <= hi && lo <= Regions.Signed.of(span.to) && hi >= Regions.Signed.of(span.from)
      }
    else
      start.zip(end).exists { (lo, hi) =>
        lo.isFinite && hi.isFinite && lo <= hi && lo <= Regions.Signed.of(span.to) && hi >= Regions.Signed.of(span.from)
      } && !properties.field("precision").asText.contains("imprecise")

  extension (point: MapPoints)
    def weight: Long = point.properties.field("n").asNumber.filter(_.isFinite).fold(1L)(_.toLong.max(1L))
    def title: String = point.properties
      .field("label")
      .asText
      .orElse(point.properties.field("assetName").asText)
      .getOrElse(if point.weight > 1 then s"${point.weight} ${point.kind.label.toLowerCase(Locale.ROOT)} nearby"
      else "Unnamed")
    def note: String = point.properties
      .field("claim")
      .asText
      .orElse(point.properties.field("caption").asText)
      .orElse(point.properties.field("kind").asText)
      .getOrElse(point.kind.label)

  def hover(properties: JsValue): String =
    val start = properties
      .field("periodStart")
      .asNumber
      .orElse(properties.field("notBefore").asNumber)
      .orElse(properties.field("beginBy").asNumber)
      .orElse(properties.field("lo").asNumber)
    val end = properties
      .field("periodEnd")
      .asNumber
      .orElse(properties.field("notAfter").asNumber)
      .orElse(properties.field("endFrom").asNumber)
      .orElse(properties.field("hi").asNumber)
    val dates = Year.span(
      start = start.filter(_.isFinite).map(Regions.Signed.year),
      end = end.filter(_.isFinite).map(Regions.Signed.year)
    )
    val siteType = properties.field("siteType").asText.flatMap(PointLayers.Word.read).map(SiteKind.label)
    val detail =
      (siteType.toVector ++ Vector("claim", "caption", "kind", "tier", "sourceKind")
        .flatMap(name => properties.field(name).asText)).distinct
    (detail ++ Option.when(dates.nonEmpty)(dates)).mkString(" · ")

  def selected(
      points: Vector[MapPoints],
      layers: PointLayers,
      span: Regions,
      view: PointLayers.View = PointLayers.View.Period
  ): Vector[MapPoints] =
    points
      .filter(point =>
        (point.dated(span) || (view == PointLayers.View.Timeless && point.kind == PointLayers.Kind.Findings) ||
          (layers.undatedShown(point.kind, view) && undated(point.properties))) &&
          layers.accepts(point.kind, point.properties)
      )
      .distinctBy(_.key)

  def undated(properties: JsValue): Boolean =
    val cell = properties.field("n").asNumber.exists(_ > 1)
    val stated = Vector("periodStart", "periodEnd", "notBefore", "notAfter", "beginBy", "endFrom")
      .flatMap(name => properties.field(name).asNumber)
      .exists(_.isFinite)
    if cell then properties.field("u").asNumber.exists(_ > 0) else !stated

  def merged(untiled: Vector[MapPoints], tiled: Vector[MapPoints]): Vector[MapPoints] =
    val covered = tiled.map(_.kind).toSet
    untiled.filterNot(point => covered.contains(point.kind)) ++ tiled

  def collection(points: Vector[MapPoints]): JsValue =
    JsValue.record("type" -> JsValue.Text("FeatureCollection"), "features" -> JsValue.Listed(points.map(_.feature)))
