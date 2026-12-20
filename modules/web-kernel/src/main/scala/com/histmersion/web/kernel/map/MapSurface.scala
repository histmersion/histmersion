package com.histmersion
package web.kernel.map

import com.raquo.laminar.api.L.{EventBus, EventStream, Var}
import org.scalajs.dom.HTMLElement

import scala.scalajs.js.{undefined, Any as JsAny, Array as JsArray, JavaScriptException, JSON}

final class MapSurface private (private val gl: GlMap):
  private val overlays: Var[Vector[MapSurface.Overlay]] = Var(Vector.empty)
  private val styleReady: Var[Boolean] = Var(false)
  private val cameras: EventBus[Camera] = EventBus()
  private val contourAddresses: Var[Map[String, String]] = Var(Map.empty)
  private val idles: Var[Int] = Var(0)
  private val counted: Var[Vector[MapSurface.LayerId]] = Var(Vector.empty)

  val moved: EventStream[Camera] = cameras.events

  def camera: Camera =
    val centre = gl.getCenter()
    Camera(Position(Latitude.degrees(centre.lat), Longitude.degrees(centre.lng).wrapped), Zoom.level(gl.getZoom()))

  def container: HTMLElement = gl.getContainer()

  def jump(to: Camera, motion: MapSurface.Motion): Unit =
    val target = new GlCamera:
      val center = JsArray(to.centre.longitude.inDegrees, to.centre.latitude.inDegrees)
      val zoom = to.zoom.inLevels
      val duration = motion match
        case MapSurface.Motion.Animated => undefined
        case MapSurface.Motion.Still    => 0.0
      val essential = true
    val _ = gl.easeTo(target)

  def restyle(style: MapSurface.Look, transform: JsValue -> JsValue): Unit =
    styleReady.set(false)
    val options = new StyleOptions:
      val diff = false
      val transformStyle = (_: JsAny, next: JsAny) => transform(JsValue.of(next)).toJs
    val requested: JsAny = style match
      case MapSurface.Look.Fetched(address) => address
      case MapSurface.Look.Given(document)  => document.toJs
    val _ = gl.setStyle(requested, options)

  def overlay(id: MapSurface.SourceId, data: JsAny, layers: Vector[JsValue]): Unit =
    val placed = MapSurface.Overlay(id, data, layers)
    overlays.update(held => held.filterNot(_.id == id) :+ placed)
    if styleReady.now() then draw(placed)

  def overlayJson(id: MapSurface.SourceId, json: String, layers: Vector[JsValue]): Unit =
    val data: JsAny =
      try JSON.parse(json)
      catch case _: JavaScriptException => JsValue.record("type" -> JsValue.Text("FeatureCollection")).toJs
    overlay(id, data, layers)

  def hovering(layer: MapSurface.LayerId): EventStream[Option[Hovered]] =
    val hovers = EventBus[Option[Hovered]]()
    val _ = gl.onLayer(
      kind = "mousemove",
      layer = layer.name,
      listener = (event: GlEvent) => hovers.emit(Some(Hovered.of(event)))
    )
    val _ = gl.onLayer(kind = "mouseleave", layer = layer.name, listener = (_: GlEvent) => hovers.emit(None))
    hovers.events

  def clicked(layer: MapSurface.LayerId): EventStream[Hovered] =
    val clicks = EventBus[Hovered]()
    val _ =
      gl.onLayer(kind = "click", layer = layer.name, listener = (event: GlEvent) => clicks.emit(Hovered.of(event)))
    clicks.events

  def contours(terrain: String, deepest: Tile.Level): String =
    val key = s"$terrain@${deepest.depth}"
    contourAddresses
      .now()
      .getOrElse(
        key, {
          val dem = new DemSource(new ElevationTiles:
            val url = terrain
            val encoding = "terrarium"
            val maxzoom = deepest.depth.toDouble
            val worker = true)
          dem.setupMaplibre(MapLibreModule)
          val address = dem.contourProtocolUrl(MapSurface.contourLevels.toJs)
          contourAddresses.update(_.updated(key, address))
          address
        }
      )

  def resize(): Unit =
    val _ = gl.resize()

  def remove(): Unit = gl.remove()

  private def draw(overlay: MapSurface.Overlay): Unit =
    gl.getSource(overlay.id.name).toOption match
      case Some(source) =>
        val _ = source.setData(overlay.data)
      case None =>
        val source = new GeoJsonSourceSpec:
          val `type` = "geojson"
          val data = overlay.data
        val _ = gl.addSource(overlay.id.name, source)
        overlay.layers.foreach(layer =>
          if layer.field("id").asText.forall(id => gl.getLayer(id).isEmpty) then
            val _ = gl.addLayer(layer.toJs)
        )

  private def styled(): Unit =
    styleReady.set(true)
    overlays.now().foreach(draw)

  private def settled(): Unit = cameras.emit(camera)

  def counting(layer: MapSurface.LayerId): Unit = counted.update(held => (held :+ layer).distinct)

  private def idled(): Unit =
    idles.update(_ + 1)
    val host = gl.getContainer()
    host.setAttribute("data-map-idle", idles.now().toString)
    counted.now().foreach { layer =>
      val drawn =
        if gl.getLayer(layer.name).isEmpty then 0
        else gl.queryRenderedFeatures(JsValue.record("layers" -> JsValue.listed(JsValue.Text(layer.name))).toJs).length
      host.setAttribute(s"data-drawn-${layer.name}", drawn.toString)
    }

object MapSurface:
  final case class SourceId(name: String) derives CanEqual
  final case class LayerId(name: String) derives CanEqual

  enum Motion derives CanEqual:
    case Animated, Still

  enum Look derives CanEqual:
    case Fetched(address: String)
    case Given(document: JsValue)

  final private case class Overlay(id: SourceId, data: JsAny, layers: Vector[JsValue])

  def contourLevels: JsValue =
    def pair(minor: Double, major: Double) = JsValue.listed(JsValue.Number(minor), JsValue.Number(major))
    JsValue.record(
      "multiplier" -> JsValue.Number(1),
      "thresholds" -> JsValue.record(
        "10" -> pair(minor = 100, major = 500),
        "11" -> pair(minor = 50, major = 250),
        "12" -> pair(minor = 20, major = 100),
        "13" -> pair(minor = 10, major = 50)
      ),
      "elevationKey" -> JsValue.Text("ele"),
      "levelKey" -> JsValue.Text("level"),
      "contourLayer" -> JsValue.Text("contours")
    )

  def blank: JsValue =
    JsValue.record(
      "version" -> JsValue.Number(8),
      "sources" -> JsValue.Record(Map.empty),
      "layers" -> JsValue.Listed(Vector.empty)
    )

  def mount(host: HTMLElement, start: Camera, deepest: Zoom): MapSurface =
    val options = new GlOptions:
      val container = host
      val style = blank.toJs
      val center = JsArray(start.centre.longitude.inDegrees, start.centre.latitude.inDegrees)
      val zoom = start.zoom.inLevels
      val maxZoom = deepest.inLevels
      val attributionControl = JsValue.record("compact" -> JsValue.Flag(flag = true)).toJs
      val dragRotate = false
      val pitchWithRotate = false
    val surface = new MapSurface(new GlMap(options))
    val _ = surface.gl.on("style.load", (_: GlEvent) => surface.styled())
    val _ = surface.gl.on("moveend", (_: GlEvent) => surface.settled())
    val _ = surface.gl.on("idle", (_: GlEvent) => surface.idled())
    surface
