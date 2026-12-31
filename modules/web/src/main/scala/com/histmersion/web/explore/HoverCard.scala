package com.histmersion
package web.explore

import api.catalogue.events.Event
import api.catalogue.places.Place
import api.kernel.time.Year
import api.library.Citekey
import kernel.boundary.dom.DomValue
import web.kernel.map.{Hovered, JsValue, Viewport}
import web.shell.Preview

final case class HoverCard(
    title: String,
    note: String,
    x: Viewport.Pixels,
    y: Viewport.Pixels,
    item: Option[Preview.Item] = None
) derives CanEqual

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
        y = hovered.y,
        item = properties
          .field("id")
          .asText
          .flatMap(text => summon[DomValue[Place.Id]].read(text).toOption)
          .map(Preview.Item.Place(_))
      )
    }

  def target(properties: JsValue): Option[Preview.Item] =
    def read[T](name: String)(using dom: DomValue[T]): Option[T] =
      properties.field(name).asText.flatMap(text => dom.read(text).toOption)
    val kind = properties.field("pointKind").asText.flatMap(wire => PointLayers.Kind.values.find(_.wire == wire))
    if properties.field("clusterKey").asText.isDefined then None
    else
      kind.flatMap {
        case PointLayers.Kind.Findings | PointLayers.Kind.Pictures =>
          read[Citekey]("citekey").map(Preview.Item.Source(_))
        case PointLayers.Kind.Sites  => read[Place.Id]("id").map(Preview.Item.Place(_))
        case PointLayers.Kind.Events => read[Event.Id]("id").map(Preview.Item.Event(_))
      }
