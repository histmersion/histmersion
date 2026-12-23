package com.histmersion
package web.explore

import api.kernel.time.Year
import web.kernel.map.{Hovered, Viewport}

final case class HoverCard(title: String, note: String, x: Viewport.Pixels, y: Viewport.Pixels) derives CanEqual

object HoverCard:
  def uppermost(point: Option[HoverCard], region: Option[HoverCard]): Option[HoverCard] = point.orElse(region)

  def of(hovered: Hovered, regions: Regions): Option[HoverCard] =
    hovered.features.find(regions.dated).map { properties =>
      val period = Year.span(
        start = properties.field("periodStart").asNumber.map(Regions.Signed.year),
        end = properties.field("periodEnd").asNumber.map(Regions.Signed.year)
      )
      val kind = properties.field("kind").asText.getOrElse("place")
      HoverCard(
        title = properties.field("label").asText.getOrElse("unnamed"),
        note = if period.isEmpty then kind else s"$kind · $period",
        x = hovered.x,
        y = hovered.y
      )
    }
