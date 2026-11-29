package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.Html
import com.histmersion.lint.{tolerated, LintRule}

trait MapSurface:
  def zoom: MapSurface.Zoom
  def maxZoom: MapSurface.MaxZoom
  def setMaxZoom(z: MapSurface.MaxZoom): Unit
  def center: LatLon
  def bounds: GeoBounds

  def size: (MapSurface.Dimension, MapSurface.Dimension)
  def setView(
      at: LatLon,
      zoom: MapSurface.Zoom,
      animate: MapSurface.SetViewAnimate = MapSurface.SetViewAnimate.Instant
  ): Unit
  def setZoom(zoom: MapSurface.Zoom, animate: MapSurface.SetViewAnimate = MapSurface.SetViewAnimate.Animated): Unit =
    setView(center, zoom, animate)
  def fitBounds(
      b: GeoBounds,
      padding: MapSurface.FitBoundsPadding,
      maxZoom: MapSurface.MaxZoom,
      animate: MapSurface.FitBoundsAnimate = MapSurface.FitBoundsAnimate.Animated
  ): Unit
  def panBy(
      dx: MapSurface.PanByDx,
      dy: MapSurface.PanByDy,
      animate: MapSurface.PanByAnimate = MapSurface.PanByAnimate.Instant
  ): Unit
  def project(p: LatLon): ScreenPt
  def unproject(p: ScreenPt): LatLon

  def resize(): Unit

  def isChrome(el: dom.Element): Boolean = false

  def addControl(el: dom.HTMLElement, c: Corner): Unit = Option(corner(c)).foreach(_.appendChild(el))

  def popupBody(p: Popup): Option[dom.HTMLElement] = p.element

  def setLocked(locked: MapSurface.Locked): Unit = ()

  def resizeCount: MapSurface.ResizeCount = MapSurface.ResizeCount(0)
  def isMoving: Boolean

  def isDrawn: Boolean
  def on(kind: MapEventKind)(f: MapEvent => Unit): Subscription
  def container: dom.HTMLElement

  def overlayRoot: dom.HTMLElement

  def corner(c: Corner): dom.HTMLElement
  def setBaseMap(b: BaseMapSpec): Unit

  def credits: Seq[BaseMapSpec.Raster.Attribution] = Nil
  def shapes(id: MapSurface.ShapesId, style: ShapeStyle): ShapeSet

  def shapeSet(id: MapSurface.ShapeSetId): Option[ShapeSet]

  def shapesAt(p: ScreenPt): Seq[ShapeHit]

  def pointTiles(id: MapSurface.LayerId, layer: MapSurface.LayerId, maxZoom: MapSurface.PointTilesMaxZoom): PointTiles
  def popup(at: LatLon, html: Html, cls: MapSurface.PopupCls = MapSurface.PopupCls("")): Popup
  def closePopups(): Unit

  def drawnNames: Seq[MapSurface.LabelText]

  def baseMapAreasAt(p: ScreenPt): Seq[MapSurface.LayerId]

  def baseMapLabels: Seq[(MapSurface.LabelText, MapSurface.LabelText, ScreenPt)]

  def baseMapLayer(id: MapSurface.LayerId): Option[MapSurface.LayerId]

  def baseMapDrawn(id: MapSurface.LayerId): MapSurface.DrawnCount

  def capabilities: Capabilities

  def destroy(): Unit

object MapSurface:
  type Dimension = Dimension.T
  object Dimension extends Newtype[Double, Pure]
  type DrawnCount = DrawnCount.T
  object DrawnCount extends Newtype[Int, Pure]
  type LabelText = LabelText.T
  object LabelText extends Newtype[String, Pure]
  type LayerId = LayerId.T
  object LayerId extends Newtype[String, Pure]
  export MapEngine.MaxZoom
  type ResizeCount = ResizeCount.T
  object ResizeCount extends Newtype[Int, Pure]
  type Zoom = Zoom.T
  object Zoom extends Newtype[Double, Pure]
  enum SetViewAnimate derives CanEqual:
    case Animated, Instant
  object SetViewAnimate:
    extension (setViewAnimate: SetViewAnimate) def animated: Boolean = setViewAnimate == Animated
  type FitBoundsPadding = FitBoundsPadding.T
  object FitBoundsPadding extends Newtype[Int, Pure]
  enum FitBoundsAnimate derives CanEqual:
    case Animated, Instant
  object FitBoundsAnimate:
    extension (fitBoundsAnimate: FitBoundsAnimate) def animated: Boolean = fitBoundsAnimate == Animated
  type PanByDx = PanByDx.T
  object PanByDx extends Newtype[Double, Pure]
  type PanByDy = PanByDy.T
  object PanByDy extends Newtype[Double, Pure]
  enum PanByAnimate derives CanEqual:
    case Animated, Instant
  object PanByAnimate:
    extension (panByAnimate: PanByAnimate) def animated: Boolean = panByAnimate == Animated
  enum Locked derives CanEqual:
    case Locked, Free
  object Locked:
    extension (locked: Locked) def locked: Boolean = locked == Locked
  type ShapesId = ShapesId.T
  object ShapesId extends Newtype[String, Pure]
  type ShapeSetId = ShapeSetId.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object ShapeSetId extends Newtype[String, Pure]
  type PointTilesMaxZoom = PointTilesMaxZoom.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object PointTilesMaxZoom extends Newtype[Int, Pure]
  type PopupCls = PopupCls.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object PopupCls extends Newtype[String, Pure]
