package com.histmersion
package web.explore

import web.kernel.map.JsValue

import scala.math.round

final case class Playback(window: Regions, fadeYears: Double) derives CanEqual:
  private def from: Double = Regions.Signed.of(window.from)
  private def to: Double = Regions.Signed.of(window.to)

  def alpha(start: Double, end: Double): Double =
    if start > to || end < from - fadeYears.max(0.0) then 0.0
    else if end >= from then 1.0
    else if fadeYears <= 0 then 0.0
    else (1.0 - (from - end) / fadeYears).max(0.0)

  def shown(point: MapPoints): Option[MapPoints] =
    val start = point.properties.field("periodStart").asNumber.filter(_.isFinite)
    val end = point.properties.field("periodEnd").asNumber.filter(_.isFinite)
    start.zip(end).flatMap { (first, last) =>
      val within = alpha(start = first, end = last)
      val seen = if point.kind == PointLayers.Kind.Events then within else within.floor
      val named =
        if point.kind == PointLayers.Kind.Events then point.properties.updated("named", JsValue.Flag(flag = true))
        else point.properties
      Option.when(seen > 0)(
        if seen >= 1 then MapPoints(point.kind, point.at, named)
        else MapPoints(point.kind, point.at, named.updated("fade", JsValue.Number(Playback.stepped(seen))))
      )
    }

object Playback:
  def stepped(alpha: Double): Double = round(alpha * 20).toDouble / 20

  def fadeYears(windowYears: Double, fadeMillis: Int, tickMillis: Int): Double =
    if tickMillis <= 0 then 0.0 else windowYears * fadeMillis / tickMillis
