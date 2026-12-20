package com.histmersion
package web.explore

import api.basemap.Basemap
import kernel.boundary.dom.DomValue
import web.kernel.map.JsValue

final case class StylePlan(
    origin: StylePlan.Origin,
    downloaded: Map[String, StylePlan.Ready],
    names: MapPrefs.Shown,
    seaDepth: MapPrefs.Shown,
    nameKey: String,
    contours: Option[String]
):
  def resolved(document: JsValue): JsValue =
    val roles = document.field("metadata").field("histmersion:sources").entries.flatMap { (id, role) =>
      role.asText.map(id -> _)
    }
    val kept = document.field("sources").entries.flatMap { (id, source) =>
      roles.get(id).flatMap { role =>
        if role == StylePlan.contourRole then
          contours.map(address => id -> source.updated("tiles", JsValue.listed(JsValue.Text(address))))
        else downloaded.get(role).map(ready => id -> served(id, source, ready))
      }
    }
    val bathymetry = roles.collect { case (id, role) if role == StylePlan.bathymetry => id }.toSet
    val drawn = document
      .field("layers")
      .elements
      .filter(layer => layer.field("source").asText.forall(kept.contains))
      .filter(layer => names == MapPrefs.Shown.Visible || !layer.field("type").asText.contains("symbol"))
      .map(layer => if layer.field("source").asText.exists(bathymetry.contains) then depthShown(layer) else layer)
      .map(layer => speaking(layer))
    document
      .updated("metadata", JsValue.Absent)
      .updated("sources", JsValue.Record(kept))
      .updated("layers", JsValue.Listed(drawn))
      .updated("font-faces", StylePlan.faces(document.field("font-faces"), origin))

  private def served(id: String, source: JsValue, ready: StylePlan.Ready): JsValue =
    val tiles = source
      .field("tiles")
      .elements
      .flatMap(_.asText)
      .map(template => JsValue.Text(origin.address + template.replace("{version}", ready.version)))
    val deepest = if id == StylePlan.landCover then Some(ready.deepest.fold(7)(_.min(7))) else ready.deepest
    val credited =
      if ready.attribution.nonEmpty && id != StylePlan.landCover then JsValue.Text(ready.attribution)
      else source.field("attribution")
    source
      .updated("tiles", if tiles.isEmpty then source.field("tiles") else JsValue.Listed(tiles))
      .updated("maxzoom", deepest.fold(source.field("maxzoom"))(zoom => JsValue.Number(zoom.toDouble)))
      .updated("attribution", credited)
      .updated(
        "bounds",
        ready.bounds.fold(source.field("bounds"))(edges => JsValue.Listed(edges.map(JsValue.Number(_))))
      )

  private def depthShown(layer: JsValue): JsValue =
    val visibility = seaDepth match
      case MapPrefs.Shown.Visible => "visible"
      case MapPrefs.Shown.Hidden  => "none"
    val layout = if layer.field("layout") == JsValue.Absent then JsValue.Record(Map.empty) else layer.field("layout")
    layer.updated("layout", layout.updated("visibility", JsValue.Text(visibility)))

  private def speaking(layer: JsValue): JsValue =
    val field = layer.field("layout").field("text-field")
    if field == JsValue.Absent then layer
    else layer.updated("layout", layer.field("layout").updated("text-field", named(field)))

  private def named(expression: JsValue): JsValue = expression match
    case JsValue.Text(text)    => if text == StylePlan.languagePlaceholder then JsValue.Text(nameKey) else expression
    case JsValue.Listed(items) => JsValue.Listed(items.map(named))
    case JsValue.Absent | JsValue.Number(_) | JsValue.Flag(_) | JsValue.Record(_) => expression

object StylePlan:
  final case class Origin(address: String)

  final case class Ready(
      version: String,
      deepest: Option[Int],
      attribution: String,
      bounds: Option[Vector[Double]],
      relief: Ready.Relief
  )

  object Ready:
    enum Relief derives CanEqual:
      case Deep, Shallow

  final case class Terrain(address: String, deepest: Int) derives CanEqual

  def faces(fonts: JsValue, origin: Origin): JsValue =
    JsValue.Record(fonts.entries.view.mapValues { family =>
      JsValue.Listed(
        family.elements.map(face =>
          face.updated("url", face.field("url").asText.fold(JsValue.Absent)(url => JsValue.Text(origin.address + url)))
        )
      )
    }.toMap)

  def terrain(downloaded: Map[String, Ready], origin: Origin): Option[Terrain] =
    downloaded
      .get(terrainRole)
      .filter(_.relief == Ready.Relief.Deep)
      .map(ready =>
        Terrain(
          address = s"${origin.address}/api/basemap/terrain/{z}/{x}/{y}?v=${ready.version}",
          deepest = ready.deepest.getOrElse(8)
        )
      )

  def credit(template: String): String =
    if template.contains("openstreetmap.fr/hot") then s"$onlineCredit · tiles © Humanitarian OSM Team, OSM France"
    else onlineCredit

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def downloaded(status: Basemap.Status): Map[String, Ready] =
    status.layers
      .filter(info => info.present == Basemap.LayerInfo.Present.Present && info.error.isEmpty)
      .map { info =>
        val edges = info.bbox
          .filter(_ => info.focus.isEmpty)
          .map(bbox => written(bbox).split(',').toVector.flatMap(_.trim.toDoubleOption))
          .filter(_.size == 4)
        written(info.layer) -> Ready(
          version = info.version.fold("0")(written),
          deepest = info.maxZoom.flatMap(zoom => written(zoom).toIntOption),
          attribution = written(info.attribution),
          bounds = edges,
          relief =
            if info.focus.nonEmpty || info.onDemand.exists(_.enabled == Basemap.OnDemand.Enabled.Enabled) then
              Ready.Relief.Deep
            else Ready.Relief.Shallow
        )
      }
      .toMap

  def local(status: Basemap.Status): BaseMap.Downloaded =
    if status.available == Basemap.Status.Available.Available then BaseMap.Downloaded.Present
    else BaseMap.Downloaded.Absent

  val labelFont: String = "Noto Sans Regular"

  def online(
      template: String,
      deepest: Int,
      darkened: Boolean,
      background: JsValue,
      fonts: JsValue,
      origin: Origin
  ): JsValue =
    val tiles =
      if template.contains("{s}") then
        Vector("a", "b", "c").map(server => JsValue.Text(template.replace("{s}", server)))
      else Vector(JsValue.Text(template))
    val paint =
      if darkened then
        JsValue.record(
          "raster-brightness-min" -> JsValue.Number(0.9),
          "raster-brightness-max" -> JsValue.Number(0.06),
          "raster-hue-rotate" -> JsValue.Number(180),
          "raster-saturation" -> JsValue.Number(-0.15)
        )
      else JsValue.Record(Map.empty)
    JsValue.record(
      "version" -> JsValue.Number(8),
      "sources" -> JsValue.record(
        "online" -> JsValue.record(
          "type" -> JsValue.Text("raster"),
          "tiles" -> JsValue.Listed(tiles),
          "tileSize" -> JsValue.Number(256),
          "maxzoom" -> JsValue.Number(deepest.toDouble),
          "attribution" -> JsValue.Text(credit(template))
        )
      ),
      "layers" -> JsValue.listed(
        JsValue.record(
          "id" -> JsValue.Text("background"),
          "type" -> JsValue.Text("background"),
          "paint" -> JsValue.record("background-color" -> background)
        ),
        JsValue.record(
          "id" -> JsValue.Text("online"),
          "type" -> JsValue.Text("raster"),
          "source" -> JsValue.Text("online"),
          "paint" -> paint
        )
      ),
      "font-faces" -> faces(fonts, origin)
    )

  private val onlineCredit: String =
    "© <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a> contributors (ODbL)"
  private val contourRole: String = "contours"
  private val terrainRole: String = "terrain"
  private val bathymetry: String = "bathymetry"
  private val landCover: String = "lc"
  private val languagePlaceholder: String = "name:{lang}"
