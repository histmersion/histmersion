package com.histmersion
package web.kernel.map

final case class Hovered(features: Vector[JsValue], x: Viewport.Pixels, y: Viewport.Pixels) derives CanEqual

object Hovered:
  def of(event: GlEvent): Hovered =
    val point = JsValue.of(event.point)
    Hovered(
      features = JsValue.members(event.features, "properties"),
      x = Viewport.Pixels.of(point.field("x").asNumber.getOrElse(0.0)),
      y = Viewport.Pixels.of(point.field("y").asNumber.getOrElse(0.0))
    )
