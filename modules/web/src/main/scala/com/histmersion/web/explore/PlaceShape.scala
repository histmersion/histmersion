package com.histmersion
package web.explore

import api.catalogue.places.Place
import api.kernel.time.Year
import kernel.boundary.dom.DomValue
import web.kernel.map.{Bounds, JsValue, Latitude, Longitude, MapColour, MapSurface, Position}

final case class PlaceShape(detail: Place.Detail):
  def title: String = PlaceShape.written(detail.place.label)

  def note: String =
    val period = Year.span(start = detail.place.periodStart, end = detail.place.periodEnd)
    val kind = PlaceShape.written(detail.place.kind)
    if period.isEmpty then kind else s"$kind · $period"

  def shape: JsValue = PlaceShape.collection(features)

  def features: Vector[JsValue] =
    val geometry = detail.geometry.fold(JsValue.Absent)(text => JsValue.parsed(PlaceShape.written(text)))
    if geometry == JsValue.Absent then Vector.empty
    else
      Vector(
        JsValue.record(
          "type" -> JsValue.Text("Feature"),
          "properties" -> JsValue.Record(Map.empty),
          "geometry" -> geometry
        )
      )

  def footprints: Vector[String] =
    detail.footprints.map { footprint =>
      Vector(
        Some(PlaceShape.written(footprint.role)),
        Option(Year.span(start = footprint.period.start, end = footprint.period.end)).filter(_.nonEmpty),
        footprint.certainty.map(certainty => s"certainty ${PlaceShape.written(certainty)}"),
        footprint.accuracyM.map(accuracy => s"±${PlaceShape.written(accuracy)} m"),
        footprint.citekey.map(citekey => s"[@${PlaceShape.written(citekey)}]")
      ).flatten.mkString(" · ")
    }

object PlaceShape:
  val source: MapSurface.SourceId = MapSurface.SourceId("hm-place")

  val picked: MapSurface.SourceId = MapSurface.SourceId("hm-place-pick")

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def collection(features: Vector[JsValue]): JsValue =
    JsValue.record("type" -> JsValue.Text("FeatureCollection"), "features" -> JsValue.Listed(features))

  def none: JsValue = collection(Vector.empty)

  def chosen(shapes: Vector[PlaceShape]): JsValue = collection(shapes.flatMap(_.features))

  def corners(geometry: JsValue): Vector[(Double, Double)] =
    val coordinates = geometry.field("coordinates")
    if coordinates == JsValue.Absent then geometry.field("geometries").elements.flatMap(corners)
    else points(coordinates)

  private def points(value: JsValue): Vector[(Double, Double)] =
    val items = value.elements
    items.lift(0).flatMap(_.asNumber).zip(items.lift(1).flatMap(_.asNumber)) match
      case Some(position) => Vector(position)
      case None           => items.flatMap(points)

  def around(shapes: Vector[PlaceShape]): Option[Bounds] =
    val all = shapes.flatMap(_.features).flatMap(feature => corners(feature.field("geometry")))
    Option.when(all.nonEmpty)(
      Bounds(
        west = Longitude.degrees(all.map(_._1).min),
        south = Latitude.degrees(all.map(_._2).min),
        east = Longitude.degrees(all.map(_._1).max),
        north = Latitude.degrees(all.map(_._2).max)
      )
    )

  def shows(view: Bounds, wanted: Bounds): Boolean =
    view.contains(Position.degrees(latitude = wanted.south.inDegrees, longitude = wanted.west.inDegrees)) &&
      view.contains(Position.degrees(latitude = wanted.north.inDegrees, longitude = wanted.east.inDegrees))

  def pickLayers(accent: MapColour): Vector[JsValue] =
    Vector(
      JsValue.record(
        "id" -> JsValue.Text("hm-place-pick-fill"),
        "type" -> JsValue.Text("fill"),
        "source" -> JsValue.Text(picked.name),
        "paint" -> JsValue.record("fill-color" -> accent.paint, "fill-opacity" -> JsValue.Number(0.06))
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-place-pick-line"),
        "type" -> JsValue.Text("line"),
        "source" -> JsValue.Text(picked.name),
        "paint" -> JsValue.record(
          "line-color" -> accent.paint,
          "line-width" -> JsValue.Number(2),
          "line-opacity" -> JsValue.Number(0.9)
        )
      )
    )

  def layers(accent: MapColour): Vector[JsValue] =
    Vector(
      JsValue.record(
        "id" -> JsValue.Text("hm-place-fill"),
        "type" -> JsValue.Text("fill"),
        "source" -> JsValue.Text(source.name),
        "paint" -> JsValue.record("fill-color" -> accent.paint, "fill-opacity" -> JsValue.Number(0.12))
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-place-line"),
        "type" -> JsValue.Text("line"),
        "source" -> JsValue.Text(source.name),
        "paint" -> JsValue.record("line-color" -> accent.paint, "line-width" -> JsValue.Number(2.5))
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-place-point"),
        "type" -> JsValue.Text("circle"),
        "source" -> JsValue.Text(source.name),
        "filter" -> JsValue.listed(
          JsValue.Text("=="),
          JsValue.listed(JsValue.Text("geometry-type")),
          JsValue.Text("Point")
        ),
        "paint" -> JsValue.record("circle-color" -> accent.paint, "circle-radius" -> JsValue.Number(6))
      )
    )
