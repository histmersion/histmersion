package com.histmersion
package web.kernel.map

import com.raquo.laminar.api.L.{EventBus, EventStream, Var}
import org.scalajs.dom.{document, window, CanvasRenderingContext2D, HTMLCanvasElement, HTMLElement}

import java.util.concurrent.atomic.AtomicBoolean

import scala.compiletime.asMatchable
import scala.scalajs.js.{Any as JsAny, Array as JsArray, JavaScriptException, JSON}

final class MapSurface private (private val gl: GlMap):
  private val overlays: Var[Vector[MapSurface.Overlay]] = Var(Vector.empty)
  private val styleReady: AtomicBoolean = AtomicBoolean(false)
  private val glyphSet: Var[Vector[(MapSurface.Glyph, MapColour)]] = Var(Vector.empty)
  private val cameras: EventBus[Camera] = EventBus()
  private val contourAddresses: Var[Map[String, String]] = Var(Map.empty)
  private val idles: Var[Int] = Var(0)
  private val counted: Var[Vector[MapSurface.LayerId]] = Var(Vector.empty)
  private val vectors: Var[Vector[MapSurface.VectorOverlay]] = Var(Vector.empty)
  private val idleEvents: EventBus[Unit] = EventBus()
  private val styleEvents: EventBus[JsValue] = EventBus()

  val moved: EventStream[Camera] = cameras.events
  val styles: EventStream[JsValue] = styleEvents.events
  val idle: EventStream[Unit] = idleEvents.events

  def viewport: Viewport = Viewport(
    camera,
    width = Viewport.Pixels.of(container.clientWidth.toDouble),
    height = Viewport.Pixels.of(container.clientHeight.toDouble)
  )

  def vectorOverlay(id: MapSurface.SourceId, source: JsValue, layers: Vector[JsValue]): Unit =
    val next = MapSurface.VectorOverlay(id, source, layers)
    if !vectors.now().contains(next) then
      vectors.now().find(_.id == id).foreach(clearVector)
      vectors.update(held => held.filterNot(_.id == id) :+ next)
      if styleReady.get() then drawVector(next)

  def clear(id: MapSurface.SourceId): Unit =
    vectors.now().filter(_.id == id).foreach(clearVector)
    vectors.update(_.filterNot(_.id == id))

  def rendered(layers: Vector[MapSurface.LayerId]): Vector[JsValue] =
    val present = layers.filter(layer => gl.getLayer(layer.name).isDefined)
    if !styleReady.get() || present.isEmpty then Vector.empty
    else
      JsValue
        .features(
          gl.queryRenderedFeatures(
            JsValue.record("layers" -> JsValue.Listed(present.map(layer => JsValue.Text(layer.name)))).toJs
          )
        )

  def clicking(layer: MapSurface.LayerId): EventStream[Hovered] =
    val clicks = EventBus[Hovered]()
    val _ =
      gl.onLayer(kind = "click", layer = layer.name, listener = (event: GlEvent) => clicks.emit(Hovered.of(event)))
    clicks.events

  def camera: Camera =
    val centre = gl.getCenter()
    Camera(Position(Latitude.degrees(centre.lat), Longitude.degrees(centre.lng).wrapped), Zoom.level(gl.getZoom()))

  def container: HTMLElement = gl.getContainer()

  def jump(to: Camera, motion: MapSurface.Motion): Unit =
    val _ = gl.easeTo(MapSurface.easing(to, motion).toJs)

  def fit(bounds: Bounds, padding: Viewport.Pixels, deepest: Zoom, motion: MapSurface.Motion): Unit =
    val _ = gl.fitBounds(
      bounds = MapSurface.corners(bounds).toJs,
      options = MapSurface.fitting(padding, deepest, motion).toJs
    )

  def restyle(style: MapSurface.Look, transform: JsValue -> JsValue): Unit =
    styleReady.set(false)
    val options = new StyleOptions:
      val diff = false
      val transformStyle = (_: JsAny, next: JsAny) =>
        val shown = transform(JsValue.of(next))
        styleEvents.emit(shown)
        shown.toJs
    val requested: JsAny = style match
      case MapSurface.Look.Fetched(address) => address
      case MapSurface.Look.Given(document)  => document.toJs
    val _ = gl.setStyle(requested, options)

  def overlay(id: MapSurface.SourceId, data: JsAny, layers: Vector[JsValue]): Unit =
    val placed = MapSurface.Overlay(id, data, layers)
    overlays.update(held => held.filterNot(_.id == id) :+ placed)
    if styleReady.get() then draw(placed)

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

  def pressed: EventStream[MapSurface.Pressed] =
    val presses = EventBus[MapSurface.Pressed]()
    val _ = gl.on(
      "contextmenu",
      (event: GlEvent) =>
        val point = JsValue.of(event.point)
        presses.emit(
          MapSurface.Pressed(
            at = Position.degrees(latitude = event.lngLat.lat, longitude = event.lngLat.lng).wrapped,
            x = Viewport.Pixels.of(point.field("x").asNumber.getOrElse(0.0)),
            y = Viewport.Pixels.of(point.field("y").asNumber.getOrElse(0.0))
          )
        )
    )
    presses.events

  def hold(held: MapSurface.Hold): Unit =
    Vector(gl.dragPan, gl.scrollZoom, gl.boxZoom, gl.doubleClickZoom, gl.keyboard, gl.touchZoomRotate).foreach {
      handler =>
        held match
          case MapSurface.Hold.Locked => handler.disable()
          case MapSurface.Hold.Free   => handler.enable()
    }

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

  def glyphs(drawn: Vector[MapSurface.Glyph], ink: MapColour): Unit =
    val fresh = drawn.filterNot(glyph => glyphSet.now().exists(_._1 == glyph))
    glyphSet.update(_ ++ fresh.map(glyph => (glyph, ink)))
    if styleReady.get() then fresh.foreach(glyph => drawGlyph(glyph, ink))

  private def drawGlyph(glyph: MapSurface.Glyph, ink: MapColour): Unit =
    if !gl.hasImage(glyph.name) then
      val ratio = window.devicePixelRatio.max(1.0)
      val side = (MapSurface.glyphSide * ratio).ceil.toInt
      val canvas = document.createElement("canvas") match
        case element: HTMLCanvasElement => Some(element)
        case _                          => None
      canvas.foreach { surface =>
        surface.width = side
        surface.height = side
        val raw: Any = surface.getContext("2d")
        raw.asMatchable match
          case context: CanvasRenderingContext2D =>
            context.scale(side / 24.0, side / 24.0)
            context.strokeStyle = ink.css
            context.lineWidth = MapSurface.glyphStroke
            context.lineCap = "round"
            context.lineJoin = "round"
            glyph.paths.foreach(path => context.stroke(new PathData(path)))
            val _ = gl.addImage(
              glyph.name,
              context.getImageData(0, 0, side.toDouble, side.toDouble),
              JsValue.record("pixelRatio" -> JsValue.Number(ratio)).toJs
            )
          case _ => ()
      }

  private def styled(): Unit =
    styleReady.set(true)
    glyphSet.now().foreach((glyph, ink) => drawGlyph(glyph, ink))
    overlays.now().foreach(draw)
    vectors.now().foreach(drawVector)

  private def clearVector(overlay: MapSurface.VectorOverlay): Unit =
    if styleReady.get() then
      overlay.layers.reverse.foreach(layer =>
        layer.field("id").asText.foreach { id =>
          if gl.getLayer(id).isDefined then
            val _ = gl.removeLayer(id)
        }
      )
      if gl.getSource(overlay.id.name).isDefined then
        val _ = gl.removeSource(overlay.id.name)

  private def drawVector(overlay: MapSurface.VectorOverlay): Unit =
    val _ = gl.addSource(overlay.id.name, overlay.source.toJs)
    overlay.layers.foreach(layer =>
      val _ = gl.addLayer(layer.toJs)
    )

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
  final case class Glyph(name: String, paths: Vector[String]) derives CanEqual

  def easing(to: Camera, motion: Motion): JsValue =
    JsValue.record(
      "center" -> JsValue.listed(
        JsValue.Number(to.centre.longitude.inDegrees),
        JsValue.Number(to.centre.latitude.inDegrees)
      ),
      "zoom" -> JsValue.Number(to.zoom.inLevels),
      "duration" -> (motion match
        case Motion.Animated => JsValue.Absent
        case Motion.Still    => JsValue.Number(0.0)),
      "essential" -> JsValue.Flag(flag = true)
    )

  def corners(bounds: Bounds): JsValue =
    JsValue.listed(
      JsValue.listed(JsValue.Number(bounds.west.inDegrees), JsValue.Number(bounds.south.inDegrees)),
      JsValue.listed(JsValue.Number(bounds.east.inDegrees), JsValue.Number(bounds.north.inDegrees))
    )

  def fitting(padding: Viewport.Pixels, deepest: Zoom, motion: Motion): JsValue =
    JsValue.record(
      "padding" -> JsValue.Number(padding.inPixels),
      "maxZoom" -> JsValue.Number(deepest.inLevels),
      "duration" -> (motion match
        case Motion.Animated => JsValue.Absent
        case Motion.Still    => JsValue.Number(0.0)),
      "essential" -> JsValue.Flag(flag = true)
    )

  def glyphSide: Double = 13.0

  def glyphStroke: Double = 2.2

  final case class SourceId(name: String) derives CanEqual
  final case class LayerId(name: String) derives CanEqual

  enum Motion derives CanEqual:
    case Animated, Still

  enum Hold derives CanEqual:
    case Free, Locked

    def toggled: Hold = this match
      case Free   => Locked
      case Locked => Free

  final case class Pressed(at: Position, x: Viewport.Pixels, y: Viewport.Pixels) derives CanEqual

  enum Look derives CanEqual:
    case Fetched(address: String)
    case Given(document: JsValue)

  final private case class Overlay(id: SourceId, data: JsAny, layers: Vector[JsValue])
  final private case class VectorOverlay(id: SourceId, source: JsValue, layers: Vector[JsValue]) derives CanEqual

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
      val attributionControl = JsValue.Flag(flag = false).toJs
      val dragRotate = false
      val pitchWithRotate = false
    val surface = new MapSurface(new GlMap(options))
    val _ = surface.gl.on("style.load", (_: GlEvent) => surface.styled())
    val _ = surface.gl.on("moveend", (_: GlEvent) => surface.settled())
    val _ = surface.gl.on("idle", (_: GlEvent) => surface.idled())
    val _ = surface.gl.on("idle", (_: GlEvent) => surface.idleEvents.emit(()))
    surface
