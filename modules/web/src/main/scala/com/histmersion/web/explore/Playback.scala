package com.histmersion
package web.explore

import web.kernel.map.JsValue

import scala.math.round

final case class Playback(window: Regions, fadeYears: Double, regionalFadeYears: Double) derives CanEqual:
  private def from: Double = Regions.Signed.of(window.from)
  private def to: Double = Regions.Signed.of(window.to)

  def alpha(start: Double, end: Double): Double = faded(start = start, end = end, fade = fadeYears)

  def regionalAlpha(start: Double, end: Double): Double = faded(start = start, end = end, fade = regionalFadeYears)

  private def faded(start: Double, end: Double, fade: Double): Double =
    if start > to || end < from - fade.max(0.0) then 0.0
    else if end >= from then 1.0
    else if fade <= 0 then 0.0
    else (1.0 - (from - end) / fade).max(0.0)

  def shown(point: MapPoints): Option[MapPoints] =
    val start = point.properties.field("periodStart").asNumber.filter(_.isFinite)
    val end = point.properties.field("periodEnd").asNumber.filter(_.isFinite)
    val event = point.kind == PointLayers.Kind.Events
    val regional = event && Playback.regional(point.properties)
    start.zip(end).flatMap { (first, last) =>
      val within = if regional then regionalAlpha(start = first, end = last) else alpha(start = first, end = last)
      val seen = if event then within else within.floor
      val named =
        if !event then point.properties
        else if regional then
          point.properties.updated("named", JsValue.Flag(flag = true)).updated("regional", JsValue.Flag(flag = true))
        else point.properties.updated("named", JsValue.Flag(flag = true))
      Option.when(seen > 0)(
        if seen >= 1 then MapPoints(point.kind, point.at, named)
        else MapPoints(point.kind, point.at, named.updated("fade", JsValue.Number(Playback.stepped(seen))))
      )
    }

object Playback:
  def stepped(alpha: Double): Double = round(alpha * 20).toDouble / 20

  def regional(properties: JsValue): Boolean = properties.field("scale").asText.contains("regional")

  def fadeYears(windowYears: Double, fadeMillis: Int, tickMillis: Int): Double =
    if tickMillis <= 0 then 0.0 else windowYears * fadeMillis / tickMillis
