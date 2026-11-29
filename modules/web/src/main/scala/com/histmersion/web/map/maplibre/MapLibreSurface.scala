package com.histmersion
package web.map.maplibre

import com.histmersion.web.map.*
import org.scalajs.dom

import scala.collection.mutable
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import com.histmersion.web.map.MapSurface
import com.histmersion.web.map.BaseMapSpec
import com.histmersion.web.Auth
import com.histmersion.web.HtmlSink
import com.histmersion.api.Html
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class MapLibreSurface(
    el: dom.HTMLElement,
    maxZoom0: MapEngine.MaxZoom,
    pixelRatio: Option[MapEngine.PixelRatio],
    caps: Capabilities
) extends MapSurface:
  import MapLibreEngine.ZoomShift

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val gl: GlMap =
    val o = js.Dynamic.literal(
      container = el,
      style = MapLibreStyles.blank(),
      center = js.Array(30.0, 37.0),
      zoom = 5 - ZoomShift,
      maxZoom = maxZoom0.value - ZoomShift,
      renderWorldCopies = true,
      attributionControl = false,
      maxPitch = 0,
      pitchWithRotate = false,
      dragRotate = false,
      touchPitch = false,
      fadeDuration = 150,
      refreshExpiredTiles = false,
      // the page follows the container's size itself ([[resize]], from MapView's observer): MapLibre's own
      // observer resized it a second time, 50 ms later, sending every move event again
      trackResize = false,
      transformRequest = ((url: String, _: String) => Auth.mapRequest(url)): js.Function2[String, String, js.Object]
    )
    pixelRatio.foreach(r => o.pixelRatio = r.value)
    MapMotion.mapLibreReduce(MotionPref.choice).foreach(r => o.reduceMotion = r)
    GlMap(o.asInstanceOf[js.Object])
  gl.touchZoomRotate.disableRotation()
  gl.keyboard.disableRotation()
  gl.addControl(NavigationControl(js.Dynamic.literal(showCompass = false).asInstanceOf[js.Object]), "top-left")
  List("top-left", "top-right", "bottom-left", "bottom-right").foreach(c =>
    Option(el.querySelector(s".maplibregl-ctrl-$c")).foreach(_.classList.add("hd-map-corner"))
  )
  gl.on("style.load", (_: GlEvent) => { shapeSets.values.foreach(_.restore()); pointSets.values.foreach(_.restore()) })
  gl.on("error", (e: GlEvent) => if e.tile.isDefined then gl.triggerRepaint())

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def zoom: MapSurface.Zoom = MapSurface.Zoom(gl.getZoom() + ZoomShift)
  def maxZoom: MapSurface.MaxZoom = MapSurface.MaxZoom.fromEngine(gl.getMaxZoom(), ZoomShift)
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def setMaxZoom(z: MapSurface.MaxZoom): Unit = { val _ = gl.setMaxZoom(z.value - ZoomShift) }
  def center: LatLon = { val c = gl.getCenter(); LatLon(c.lat, c.lng) }
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def bounds: GeoBounds =
    val b = gl.getBounds()
    GeoBounds(
      GeoBounds.South(b.getSouth()),
      GeoBounds.West(b.getWest()),
      GeoBounds.North(b.getNorth()),
      GeoBounds.East(b.getEast())
    )
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def sizeNow(): (MapSurface.Dimension, MapSurface.Dimension) =
    (MapSurface.Dimension(el.clientWidth.toDouble), MapSurface.Dimension(el.clientHeight.toDouble))
  private var sizeV: (MapSurface.Dimension, MapSurface.Dimension) = sizeNow()
  gl.on("resize", (_: GlEvent) => sizeV = sizeNow())
  def size: (MapSurface.Dimension, MapSurface.Dimension) = sizeV

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def setView(at: LatLon, z: MapSurface.Zoom, animate: MapSurface.SetViewAnimate): Unit =
    val o = js.Dynamic.literal(center = js.Array(at.lon.value, at.lat.value), zoom = z.value - ZoomShift)
    if MapLibreSurface.eases(animate.animated) then { o.essential = true; val _ = gl.easeTo(o.asInstanceOf[js.Object]) }
    else { val _ = gl.jumpTo(o.asInstanceOf[js.Object]) }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def fitBounds(
      b: GeoBounds,
      padding: MapSurface.FitBoundsPadding,
      maxZoom: MapSurface.MaxZoom,
      animate: MapSurface.FitBoundsAnimate
  ): Unit =
    val _ = gl.fitBounds(
      js.Array(js.Array(b.west.value, b.south.value), js.Array(b.east.value, b.north.value)),
      MapLibreSurface.motion(
        animate.animated,
        js.Dynamic.literal(padding = padding.value, maxZoom = maxZoom.value - ZoomShift)
      )
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def panBy(dx: MapSurface.PanByDx, dy: MapSurface.PanByDy, animate: MapSurface.PanByAnimate): Unit =
    val _ = gl.panBy(js.Array(dx.value, dy.value), MapLibreSurface.motion(animate.animated, js.Dynamic.literal()))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def project(p: LatLon): ScreenPt = { val q = gl.project(js.Array(p.lon.value, p.lat.value)); ScreenPt(q.x, q.y) }
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unproject(p: ScreenPt): LatLon = { val ll = gl.unproject(js.Array(p.x.value, p.y.value)); LatLon(ll.lat, ll.lng) }

  def resize(): Unit =
    val now = sizeNow()
    if now != sizeV then
      sizeV = now
      resizes += 1
      val _ = gl.resize()
      val _ = gl.redraw()
  private var resizes = 0
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  override def resizeCount: MapSurface.ResizeCount = MapSurface.ResizeCount(resizes)
  def isMoving: Boolean = gl.isMoving()
  private var idleSinceChange = false
  List("movestart", "dataloading").foreach(e => gl.on(e, (_: GlEvent) => idleSinceChange = false))
  gl.on("idle", (_: GlEvent) => idleSinceChange = true)
  def isDrawn: Boolean = idleSinceChange && !gl.isMoving() && gl.loaded() && gl.areTilesLoaded()
  def capabilities: Capabilities = caps

  private var lang = "en"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def drawnNames: Seq[MapSurface.LabelText] =
    val style = gl.getStyle()
    if style == null || js.isUndefined(style) then Nil
    else
      val symbols = style.layers
        .asInstanceOf[js.Array[js.Dynamic]]
        .filter(l =>
          l.`type`.toString == "symbol" &&
            !shapeSets.values.exists(_.layerIds.contains(MapSurface.LayerId(l.id.toString)))
        )
        .map(_.id.toString)
      if symbols.isEmpty then Nil
      else
        val key = if lang == "local" then "name" else s"name:$lang"
        gl.queryRenderedFeatures(
          js.undefined.asInstanceOf[js.Array[Double]],
          js.Dynamic.literal(layers = symbols).asInstanceOf[js.Object]
        ).toSeq
          .flatMap(f =>
            f.properties
              .get(key)
              .orElse(f.properties.get("name:en"))
              .orElse(f.properties.get("name"))
              .map(t => MapSurface.LabelText(t.toString))
          )
          .distinct
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def baseMapLabels: Seq[(MapSurface.LabelText, MapSurface.LabelText, ScreenPt)] =
    val style = gl.getStyle()
    if style == null || js.isUndefined(style) then Nil
    else
      val symbols = style.layers
        .asInstanceOf[js.Array[js.Dynamic]]
        .filter(l =>
          l.`type`.toString == "symbol" &&
            !shapeSets.values.exists(_.layerIds.contains(MapSurface.LayerId(l.id.toString)))
        )
        .map(_.id.toString)
      if symbols.isEmpty then Nil
      else
        val key = if lang == "local" then "name" else s"name:$lang"
        gl.queryRenderedFeatures(
          js.undefined.asInstanceOf[js.Array[Double]],
          js.Dynamic.literal(layers = symbols).asInstanceOf[js.Object]
        ).toSeq
          .flatMap { f =>
            val text =
              f.properties.get(key).orElse(f.properties.get("name:en")).orElse(f.properties.get("name")).map(_.toString)
            val g = f.asInstanceOf[js.Dynamic].geometry
            val at: Option[LatLon] = g.`type`.toString match
              case "Point"      => ShapeHits.point(g)
              case "LineString" =>
                val cs = g.coordinates.asInstanceOf[js.Array[js.Array[Double]]]
                cs.lift(cs.length / 2).map(c => LatLon(LatLon.Lat(c(1)), LatLon.Lon(c(0))))
              case "MultiLineString" =>
                val cs = g.coordinates.asInstanceOf[js.Array[js.Array[js.Array[Double]]]].flatMap(identity)
                cs.lift(cs.length / 2).map(c => LatLon(LatLon.Lat(c(1)), LatLon.Lon(c(0))))
              case _ => None
            for t <- text; a <- at
            yield (MapSurface.LabelText(f.layer.id.toString), MapSurface.LabelText(t), project(a))
          }
          .distinctBy((l, t, _) => (l, t))
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def baseMapAreasAt(p: ScreenPt): Seq[MapSurface.LayerId] =
    val style = gl.getStyle()
    if style == null || js.isUndefined(style) then Nil
    else
      val fills = style.layers
        .asInstanceOf[js.Array[js.Dynamic]]
        .filter(l =>
          l.`type`.toString == "fill" &&
            !shapeSets.values.exists(_.layerIds.contains(MapSurface.LayerId(l.id.toString)))
        )
        .map(_.id.toString)
      if fills.isEmpty then Nil
      else
        gl.queryRenderedFeatures(
          js.Array(p.x.value, p.y.value),
          js.Dynamic.literal(layers = fills).asInstanceOf[js.Object]
        ).toSeq
          .map(f => MapSurface.LayerId(s"${f.layer.id}:${f.properties.get("kind").fold("")(_.toString)}"))
          .distinct
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def baseMapLayer(id: MapSurface.LayerId): Option[MapSurface.LayerId] =
    gl.getLayer(id.value)
      .toOption
      .map(_ =>
        MapSurface.LayerId(
          Option(gl.getLayoutProperty(id.value, "visibility")).filterNot(js.isUndefined).fold("visible")(_.toString)
        )
      )
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def baseMapDrawn(id: MapSurface.LayerId): MapSurface.DrawnCount =
    if gl.getLayer(id.value).isEmpty then MapSurface.DrawnCount(0)
    else
      MapSurface.DrawnCount(
        gl.queryRenderedFeatures(
          js.undefined.asInstanceOf[js.Array[Double]],
          js.Dynamic.literal(layers = js.Array(id.value)).asInstanceOf[js.Object]
        ).length
      )
  def destroy(): Unit = gl.remove()

  private def name(k: MapEventKind): String = k match
    case MapEventKind.MoveStart    => "movestart"
    case MapEventKind.Move         => "move"
    case MapEventKind.MoveEnd      => "moveend"
    case MapEventKind.ZoomStart    => "zoomstart"
    case MapEventKind.ZoomEnd      => "zoomend"
    case MapEventKind.Resize       => "resize"
    case MapEventKind.Click        => "click"
    case MapEventKind.PointerMove  => "mousemove"
    case MapEventKind.PointerOut   => "mouseout"
    case MapEventKind.BaseMapReady => "hd-basemap"

  private val ready = mutable.ListBuffer.empty[MapEvent => Unit]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def on(kind: MapEventKind)(f: MapEvent => Unit): Subscription =
    if kind == MapEventKind.BaseMapReady then
      ready += f
      () => { val _ = ready -= f }
    else
      val h: js.Function1[js.Dynamic, Unit] = e =>
        val pt = Option(e.point)
          .filterNot(js.isUndefined)
          .map(p => ScreenPt(ScreenPt.X(p.x.asInstanceOf[Double]), ScreenPt.Y(p.y.asInstanceOf[Double])))
        val ll = Option(e.lngLat)
          .filterNot(js.isUndefined)
          .map(l => LatLon(LatLon.Lat(l.lat.asInstanceOf[Double]), LatLon.Lon(l.lng.asInstanceOf[Double])))
        val ne = Option(e.originalEvent).filterNot(js.isUndefined).map(_.asInstanceOf[dom.Event])
        f(MapEvent(pt, ll, ne))
      val n = name(kind)
      gl.asInstanceOf[js.Dynamic].on(n, h)
      () => { val _ = gl.asInstanceOf[js.Dynamic].off(n, h) }

  def container: dom.HTMLElement = el
  def overlayRoot: dom.HTMLElement = gl.getCanvasContainer()
  def corner(c: Corner): dom.HTMLElement =
    val cls = c match
      case Corner.TopLeft     => "top-left"
      case Corner.TopRight    => "top-right"
      case Corner.BottomLeft  => "bottom-left"
      case Corner.BottomRight => "bottom-right"
    el.querySelector(s".maplibregl-ctrl-$cls").asInstanceOf[dom.HTMLElement]

  private var generation = 0

  private var lastSpec: Option[BaseMapSpec] = None
  private var leaving = false
  dom.window.addEventListener("pagehide", (_: dom.Event) => leaving = true)
  dom.window.addEventListener("pageshow", (_: dom.Event) => leaving = false)

  private var creditsV: Seq[BaseMapSpec.Raster.Attribution] = Nil
  override def credits: Seq[BaseMapSpec.Raster.Attribution] = creditsV

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G5TextBranch,
    "the browser reports a fetch cut short on purpose only as a JS error named AbortError, which Scala.js hands over as the exception's message"
  )
  def setBaseMap(b: BaseMapSpec): Unit =
    generation += 1
    b match
      case v: BaseMapSpec.Vector => lang = v.lang.value
      case _                     => ()
    val mine = generation
    val sameStyle = (lastSpec, b) match
      case (Some(p: BaseMapSpec.Vector), v: BaseMapSpec.Vector) =>
        p.style == v.style && p.status == v.status && p.reduced == v.reduced
      case _ => false
    lastSpec = Some(b)
    def make(retry: Boolean): Unit =
      MapLibreStyles.style(b, MapLibreStyles.Origin(dom.window.location.origin)).onComplete {
        case scala.util.Success(style) =>
          if mine == generation then
            val _ = dom.window.requestAnimationFrame(_ =>
              val _ = dom.window.requestAnimationFrame(_ =>
                val _ = dom.window.setTimeout(
                  () =>
                    if mine == generation then
                      creditsV = MapLibreStyles.credits(style.asInstanceOf[js.Dynamic])
                      val overlays = shapeSets.keySet.toSet ++ pointSets.keySet
                      val carry: js.Function2[js.Dynamic, js.Dynamic, js.Dynamic] =
                        (previous, next) => MapLibreStyles.carryOverlays(previous, next, overlays)
                      val options =
                        if sameStyle then js.Dynamic.literal(diff = true, transformStyle = carry)
                        else js.Dynamic.literal(diff = false)
                      val _ = gl.setStyle(style, options.asInstanceOf[js.Object])
                      gl.once("idle", (_: GlEvent) => if mine == generation then ready.toList.foreach(_(MapEvent())))
                      gl.triggerRepaint(),
                  0
                )
              )
            )
        case scala.util.Failure(e) =>
          // a fetch cut short by leaving the page (Firefox answers NetworkError before `pagehide`) or by a
          // newer choice is no failure: asked once more a moment later, it is reported only when that fails too
          if mine == generation && !leaving && !e.getMessage.contains("AbortError") then
            if retry then {
              val _ = dom.window.setTimeout(() => if mine == generation && !leaving then make(retry = false), 1000)
            } else dom.console.error(s"the base map could not be made: ${e.getMessage}")
      }
    make(retry = true)

  private val shapeSets = mutable.LinkedHashMap.empty[String, GlShapes]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def shapes(id: MapSurface.ShapesId, style: ShapeStyle): ShapeSet =
    shapeSets.getOrElseUpdate(id.value, GlShapes(gl, NoMap.Shapes.Id(id.value), style))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def shapeSet(id: MapSurface.ShapeSetId): Option[ShapeSet] = shapeSets.get(id.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def shapesAt(p: ScreenPt): Seq[ShapeHit] =
    val at = unproject(p)
    shapeSets.values.toSeq.reverse
      .filter(_.look.interactive.interactive)
      .flatMap(set => set.under(at, p, this).map(fid => ShapeHit(ShapeHit.Set(set.id.value), fid)))

  private val pointSets = mutable.LinkedHashMap.empty[String, GlPointTiles]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pointTiles(id: MapSurface.LayerId, layer: MapSurface.LayerId, maxZoom: MapSurface.PointTilesMaxZoom): PointTiles =
    pointSets.getOrElseUpdate(id.value, GlPointTiles(gl, id, layer, maxZoom))

  private val popups = mutable.ListBuffer.empty[GlPopup]

  override def isChrome(e: dom.Element): Boolean = e.closest(".maplibregl-popup, .maplibregl-ctrl") != null

  override def addControl(c: dom.HTMLElement, at: Corner): Unit =
    c.classList.add("maplibregl-ctrl")
    Option(corner(at)).foreach(_.appendChild(c))

  override def popupBody(p: Popup): Option[dom.HTMLElement] =
    p.element.map(e =>
      Option(e.querySelector(".maplibregl-popup-content")).collect { case h: dom.HTMLElement => h }.getOrElse(e)
    )

  override def setLocked(locked: MapSurface.Locked): Unit =
    List(gl.dragPan, gl.scrollZoom, gl.boxZoom, gl.doubleClickZoom, gl.keyboard, gl.touchZoomRotate).foreach { h =>
      if locked.locked then h.disable() else h.enable()
    }
    if !locked.locked then
      gl.touchZoomRotate.disableRotation()
      gl.keyboard.disableRotation()
    el.classList.toggle("is-map-locked", locked.locked)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def popup(at: LatLon, html: Html, cls: MapSurface.PopupCls): Popup =
    closePopups()
    val p = GlPopup(
      js.Dynamic
        .literal(
          closeButton = true,
          closeOnClick = true,
          maxWidth = "340px",
          offset = 14,
          className = s"hd-popup ${cls.value}".trim
        )
        .asInstanceOf[js.Object]
    )
    p.setLngLat(js.Array(at.lon.value, at.lat.value)).setDOMContent(HtmlSink.fragment(html)).addTo(gl)
    popups += p
    p.on("close", _ => { val _ = popups -= p })
    new Popup:
      def close(): Unit = { val _ = p.remove() }
      def isOpen: Boolean = p.isOpen()
      def element: Option[dom.HTMLElement] = Option(p.getElement()).filterNot(js.isUndefined)

  def closePopups(): Unit = popups.toList.foreach(_.remove())

object MapLibreSurface:
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  private[web] def eases(animated: Boolean): Boolean = animated && MotionPref.animate()

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private[web] def motion(animated: Boolean, o: js.Dynamic): js.Object =
    val e = eases(animated)
    o.animate = e
    if e then o.essential = true
    o.asInstanceOf[js.Object]
