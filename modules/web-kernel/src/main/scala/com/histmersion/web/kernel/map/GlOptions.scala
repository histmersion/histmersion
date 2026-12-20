package com.histmersion
package web.kernel.map

import org.scalajs.dom.HTMLElement

import scala.scalajs.js.{Any as JsAny, Array as JsArray, Object as JsObject}

trait GlOptions extends JsObject:
  val container: HTMLElement
  val style: JsAny
  val center: JsArray[Double]
  val zoom: Double
  val maxZoom: Double
  val attributionControl: JsAny
  val dragRotate: Boolean
  val pitchWithRotate: Boolean
