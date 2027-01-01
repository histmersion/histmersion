package com.histmersion
package web.explore

import api.catalogue.places.Place
import api.kernel.time.Year
import kernel.boundary.dom.DomValue
import web.kernel.map.{JsValue, MapColour, MapSurface}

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
