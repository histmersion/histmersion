package com.histmersion
package web.explore

import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.time.Year
import kernel.Newtype
import web.kernel.map.{JsValue, MapColour, MapSurface}

import io.github.iltotore.iron.constraint.any.Pure

final case class Regions(from: Year, to: Year) derives CanEqual:
  def asked(states: PointLayers.States): (
      Option[Place.Kind],
      Option[Year],
      Option[PlacesOperations.Limit],
      Option[Year],
      Option[Year],
      Option[PlacesOperations.Pick]
  ) =
    (
      Some(Place.Kind("polity")),
      None,
      None,
      Some(from),
      Some(to),
      Some(states.pick)
    )

  def middle: Year = Regions.Signed.year((Regions.Signed.of(from) + Regions.Signed.of(to)) / 2)

  def dated(properties: JsValue): Boolean =
    (properties.field("periodStart").asNumber, properties.field("periodEnd").asNumber) match
      case (Some(start), Some(end)) => start <= Regions.Signed.of(to) && end >= Regions.Signed.of(from)
      case _                        => false

  def filter: JsValue =
    JsValue.listed(
      JsValue.Text("all"),
      JsValue.listed(JsValue.Text("has"), JsValue.Text("periodStart")),
      JsValue.listed(JsValue.Text("has"), JsValue.Text("periodEnd")),
      JsValue.listed(JsValue.Text("<="), Regions.get("periodStart"), JsValue.Number(Regions.Signed.of(to))),
      JsValue.listed(JsValue.Text(">="), Regions.get("periodEnd"), JsValue.Number(Regions.Signed.of(from)))
    )

  def colour(ramp: Vector[MapColour]): JsValue =
    val low = Regions.Signed.of(from)
    val high = Regions.Signed.of(to)
    ramp.headOption match
      case None                                        => JsValue.Absent
      case Some(only) if ramp.size == 1 || high <= low => only.paint
      case Some(_)                                     =>
        val middle = JsValue.listed(
          JsValue.Text("/"),
          JsValue.listed(JsValue.Text("+"), Regions.get("periodStart"), Regions.get("periodEnd")),
          JsValue.Number(2)
        )
        val stops = ramp.zipWithIndex.flatMap { (colour, index) =>
          Vector(JsValue.Number(low + (high - low) * index / (ramp.size - 1)), colour.paint)
        }
        JsValue.Listed(Vector(JsValue.Text("interpolate"), JsValue.listed(JsValue.Text("linear")), middle) ++ stops)

  def layers(ramp: Vector[MapColour], ink: MapColour, halo: MapColour): Vector[JsValue] =
    val source = JsValue.Text(Regions.source.name)
    Vector(
      JsValue.record(
        "id" -> JsValue.Text(Regions.fill.name),
        "type" -> JsValue.Text("fill"),
        "source" -> source,
        "filter" -> filter,
        "paint" -> JsValue.record("fill-color" -> colour(ramp), "fill-opacity" -> JsValue.Number(0.22))
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-regions-line"),
        "type" -> JsValue.Text("line"),
        "source" -> source,
        "filter" -> filter,
        "paint" -> JsValue.record("line-color" -> colour(ramp), "line-width" -> JsValue.Number(1.2))
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-regions-label"),
        "type" -> JsValue.Text("symbol"),
        "source" -> source,
        "filter" -> filter,
        "layout" -> JsValue.record(
          "text-field" -> Regions.get("label"),
          "text-font" -> JsValue.listed(JsValue.Text(StylePlan.labelFont)),
          "text-size" -> JsValue.Number(12),
          "symbol-placement" -> JsValue.Text("point"),
          "text-max-width" -> JsValue.Number(8)
        ),
        "paint" -> JsValue.record(
          "text-color" -> ink.paint,
          "text-halo-color" -> halo.paint,
          "text-halo-width" -> JsValue.Number(1.5)
        )
      )
    )

object Regions:
  val source: MapSurface.SourceId = MapSurface.SourceId("hm-regions")
  val fill: MapSurface.LayerId = MapSurface.LayerId("hm-regions-fill")

  private def get(name: String): JsValue = JsValue.listed(JsValue.Text("get"), JsValue.Text(name))

  type Signed = Signed.T
  object Signed extends Newtype[Long, Pure]:
    def of(year: Year): Double = unwrap(lift.carried(year)).toDouble

    def year(number: Double): Year = Year.lift.carried(carry(number.round))
