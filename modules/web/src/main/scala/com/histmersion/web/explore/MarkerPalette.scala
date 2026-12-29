package com.histmersion
package web.explore

import api.kernel.style.Token
import web.kernel.map.JsValue

final case class MarkerPalette(ramp: PeriodRamp, span: Regions, pictures: Map[String, PeriodRamp.Colour]):
  private val low: Double = Regions.Signed.of(span.from).min(Regions.Signed.of(span.to))
  private val high: Double = Regions.Signed.of(span.from).max(Regions.Signed.of(span.to))

  def position(mid: Double): Double = if high == low then 0.5 else (mid - low) / (high - low)

  def tone(position: Double, certainty: Certainty): PeriodRamp.Colour =
    ramp.stopAt(position).fold(PeriodRamp.Colour.written(""))(stop => PeriodRamp.Colour.of(certainty.tinted(stop)))

  def single(point: MapPoints): PeriodRamp.Colour =
    if point.weight > 1 then ends(Vector(point))._1
    else
      val mid = MarkerPalette.mids(point).headOption
      point.kind match
        case PointLayers.Kind.Findings => tone(mid.fold(0.0)(position), Certainty.read(point.properties))
        case PointLayers.Kind.Events | PointLayers.Kind.Sites =>
          tone(mid.fold(0.5)(position), Certainty.noSay)
        case PointLayers.Kind.Pictures =>
          mid.fold(MarkerPalette.pictureColour(point.properties, pictures))(at => tone(position(at), Certainty.noSay))

  def ends(points: Vector[MapPoints]): (PeriodRamp.Colour, PeriodRamp.Colour) =
    val certainty = Certainty.worst(
      points.collect { case point if point.kind == PointLayers.Kind.Findings => Certainty.read(point.properties) }
    )
    val mids = points.flatMap(MarkerPalette.mids)
    if mids.isEmpty then
      val undated = tone(0.0, certainty)
      (undated, undated)
    else (tone(position(mids.min), certainty), tone(position(mids.max), certainty))

object MarkerPalette:
  def mids(point: MapPoints): Vector[Double] =
    def number(name: String): Option[Double] = point.properties.field(name).asNumber.filter(_.isFinite)
    if point.weight > 1 then Vector(number("lo"), number("hi")).flatten.distinct
    else number("periodStart").zip(number("periodEnd")).map((start, end) => (start + end) / 2).toVector

  def pictureTokens: Vector[(String, Token)] = Vector(
    "figure" -> Token.MediaFigure,
    "photo" -> Token.MediaPhoto,
    "map" -> Token.MediaMap,
    "plan" -> Token.MediaPlan,
    "scan" -> Token.MediaScan,
    "default" -> Token.MediaDefault
  )

  def pictureColour(properties: JsValue, pictures: Map[String, PeriodRamp.Colour]): PeriodRamp.Colour =
    pictures
      .get(properties.field("kind").asText.getOrElse("scan"))
      .orElse(pictures.get("default"))
      .getOrElse(PeriodRamp.Colour.written(""))
