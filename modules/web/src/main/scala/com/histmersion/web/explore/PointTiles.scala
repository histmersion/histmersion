package com.histmersion
package web.explore

import api.catalogue.events.EventsOperations
import api.catalogue.maptiles.MapTilesOperations
import api.settings.instance.UiConfig
import web.kernel.map.{JsValue, MapSurface, Tile}
import web.kernel.request.{Call, Encoding}

object PointTiles:
  def source(kind: PointLayers.Kind): MapSurface.SourceId = MapSurface.SourceId(s"hm-tiles-${kind.wire}")
  def layer(kind: PointLayers.Kind): MapSurface.LayerId = MapSurface.LayerId(s"hm-tiles-${kind.wire}-read")

  def events(span: Regions, layers: PointLayers, limit: Option[EventsOperations.Limit]): EventsOperations.ListInput =
    selection(PointLayers.Kind.Events, span, layers, limit)

  private def selection(
      kind: PointLayers.Kind,
      span: Regions,
      layers: PointLayers,
      limit: Option[EventsOperations.Limit]
  ): EventsOperations.ListInput =
    val selectedKind = kind match
      case PointLayers.Kind.Events                            => layers.filters.get(PointLayers.Field.EventKind)
      case PointLayers.Kind.Pictures                          => layers.filters.get(PointLayers.Field.MediaKind)
      case PointLayers.Kind.Findings | PointLayers.Kind.Sites => None
    (
      None,
      Vector.empty,
      Vector.empty,
      Some(span.from),
      Some(span.to),
      limit,
      None,
      None,
      None,
      selectedKind.map(word => EventsOperations.Kind.lift.rewrapped(word)),
      None,
      None,
      layers.filters.get(PointLayers.Field.EventTier).map(word => EventsOperations.Tier.lift.rewrapped(word)),
      Some(true),
      None,
      EventsOperations.SourceFacets.none
    )

  def template(
      kind: PointLayers.Kind,
      span: Regions,
      layers: PointLayers,
      view: PointLayers.View = PointLayers.View.Period
  ): Option[String] =
    kind.tile.flatMap(layer => served(layer, kind, span, layers, view))

  private def served(
      layer: MapTilesOperations.Layer,
      kind: PointLayers.Kind,
      span: Regions,
      layers: PointLayers,
      view: PointLayers.View
  ): Option[String] =
    val asked = MapTilesOperations.Request(
      MapTilesOperations.Address(
        layer,
        MapTilesOperations.Zoom(0),
        MapTilesOperations.Column(0L),
        MapTilesOperations.Row(0L)
      ),
      selection(kind, span, layers, None),
      MapTilesOperations.Filters(
        layers.filters.get(PointLayers.Field.SiteType).map(word => MapTilesOperations.SiteType.lift.rewrapped(word)),
        layers.filters.get(PointLayers.Field.Provider).map(word => MapTilesOperations.Provider.lift.rewrapped(word)),
        layers.filters.get(PointLayers.Field.License).map(word => MapTilesOperations.License.lift.rewrapped(word)),
        if layers.undatedShown(kind, view) then MapTilesOperations.Undated.Include
        else MapTilesOperations.Undated.Exclude
      ),
      None
    )
    Encoding.call(MapTilesOperations.operation(MapTilesOperations.Tile), asked).map { call =>
      val path = call.segments.dropRight(3).map(Call.component).mkString("/", "/", "/{z}/{x}/{y}")
      val query = if call.query.isEmpty then ""
      else call.query.map((key, value) => s"${Call.component(key)}=${Call.component(value)}").mkString("?", "&", "")
      path + query
    }

  def attach(
      surface: MapSurface,
      kind: PointLayers.Kind,
      span: Regions,
      layers: PointLayers,
      config: UiConfig.MapTiles,
      view: PointLayers.View
  ): Unit =
    if !layers.visible(kind) then surface.clear(source(kind))
    else
      template(kind, span, layers, view).foreach { address =>
        surface.vectorOverlay(
          source(kind),
          JsValue.record(
            "type" -> JsValue.Text("vector"),
            "tiles" -> JsValue.listed(JsValue.Text(address)),
            "maxzoom" -> JsValue.Number(Tile.Level.lift.carried(config.maxZoom).depth.toDouble)
          ),
          Vector(
            JsValue.record(
              "id" -> JsValue.Text(layer(kind).name),
              "source" -> JsValue.Text(source(kind).name),
              "source-layer" -> JsValue.Text(kind.wire),
              "type" -> JsValue.Text("circle"),
              "paint" -> JsValue.record("circle-radius" -> JsValue.Number(1), "circle-opacity" -> JsValue.Number(0))
            )
          )
        )
      }
