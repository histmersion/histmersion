package com.histmersion
package web.explore

import api.basemap.Basemap
import api.kernel.style.Token
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.kernel.map.{MapColour, MapSurface, Tile, Zoom}

import org.scalajs.dom.window

import scala.scalajs.js.JavaScriptException

final class BaseStyle(ui: UiConfig, basemap: Basemap.Status):
  val local: BaseMap.Offline = BaseMap.Offline(
    downloaded = StylePlan.local(basemap),
    source = BaseMap.Source.of(BaseStyle.written(ui.baseMapSource)),
    lacking = basemap.styles
      .flatMap(style =>
        BaseMap.read(BaseStyle.written(style.id)).map(base => base -> style.missing.map(BaseStyle.written(_)))
      )
      .toMap
  )
  val downloaded: Map[String, StylePlan.Ready] = StylePlan.downloaded(basemap)
  val configured: MapTone = MapTone.configured(BaseStyle.written(ui.tilesTone))
  val origin: StylePlan.Origin = StylePlan.Origin(window.location.origin)
  val deepest: Zoom =
    Zoom.of(Tile.Level.lift.carried(ui.tilesMaxZoom).deeper(Tile.Level.lift.carried(basemap.mapMaxZoom)))

  def chosen(prefs: MapPrefs): ExplorePage.Choice = ExplorePage.Choice.of(prefs, local)

  def restyle(mounted: MapSurface, chosen: ExplorePage.Choice): Unit =
    chosen.base.vector match
      case Some(style) =>
        val plan = StylePlan(
          origin = origin,
          downloaded = downloaded,
          names = chosen.names,
          seaDepth = chosen.seaDepth,
          nameKey = chosen.language.nameKey,
          contours = contours(mounted, chosen)
        )
        mounted.restyle(MapSurface.Look.Fetched(style.address), document => plan.resolved(document))
      case None =>
        val template = chosen.base.online match
          case Some(BaseMap.OnlineTiles.Muted)             => BaseStyle.written(ui.tilesMuted)
          case Some(BaseMap.OnlineTiles.Configured) | None => BaseStyle.written(ui.tiles)
        val deepestOnline = Tile.Level.lift.carried(ui.tilesMaxZoom).depth
        val darkened = chosen.base.darkened(configured)
        val background = MapColour.of(Token.Surface, mounted.container).paint
        val here = origin
        mounted.restyle(
          MapSurface.Look.Fetched(BaseMap.VectorStyle.Readable.address),
          document =>
            StylePlan.online(
              template = template,
              deepest = deepestOnline,
              darkened = darkened,
              background = background,
              fonts = document.field("font-faces"),
              origin = here
            )
        )

  private def contours(mounted: MapSurface, chosen: ExplorePage.Choice): Option[String] =
    if chosen.contours == MapPrefs.Shown.Hidden then None
    else
      StylePlan.terrain(downloaded, origin).flatMap { terrain =>
        try Some(mounted.contours(terrain.address, Tile.Level.at(terrain.deepest)))
        catch case _: JavaScriptException => None
      }

object BaseStyle:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
