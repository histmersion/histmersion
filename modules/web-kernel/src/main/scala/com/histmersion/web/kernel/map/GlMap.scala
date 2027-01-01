package com.histmersion
package web.kernel.map

import org.scalajs.dom.{HTMLElement, ImageData}

import scala.scalajs.js.{native, Any as JsAny, Array as JsArray, Function1 as JsFunction1, Object as JsObject, UndefOr}
import scala.scalajs.js.annotation.{JSGlobal, JSName}

@native
@JSGlobal("maplibregl.Map")
class GlMap(val options: GlOptions) extends JsObject:
  def on(kind: String, listener: JsFunction1[GlEvent, Unit]): GlMap = native
  @JSName("on")
  def onLayer(kind: String, layer: String, listener: JsFunction1[GlEvent, Unit]): GlMap = native
  def getCenter(): GlLngLat = native
  def getZoom(): Double = native
  def easeTo(camera: JsAny): GlMap = native
  def fitBounds(bounds: JsAny, options: JsAny): GlMap = native
  def resize(): GlMap = native
  def remove(): Unit = native
  def setStyle(style: JsAny, options: StyleOptions): GlMap = native
  def addSource(id: String, source: JsAny): GlMap = native
  def getSource(id: String): UndefOr[GlSource] = native
  def addLayer(layer: JsAny): GlMap = native
  def getLayer(id: String): UndefOr[JsObject] = native
  def getContainer(): HTMLElement = native
  def removeLayer(id: String): GlMap = native
  def removeSource(id: String): GlMap = native
  def queryRenderedFeatures(options: JsAny): JsArray[JsAny] = native
  def addImage(id: String, image: ImageData, options: JsAny): GlMap = native
  def hasImage(id: String): Boolean = native
  val dragPan: GlHandler = native
  val scrollZoom: GlHandler = native
  val boxZoom: GlHandler = native
  val doubleClickZoom: GlHandler = native
  val keyboard: GlHandler = native
  val touchZoomRotate: GlHandler = native
