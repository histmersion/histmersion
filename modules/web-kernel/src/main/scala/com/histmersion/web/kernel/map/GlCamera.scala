package com.histmersion
package web.kernel.map

import scala.scalajs.js.{Array as JsArray, Object as JsObject, UndefOr}

trait GlCamera extends JsObject:
  val center: JsArray[Double]
  val zoom: Double
  val duration: UndefOr[Double]
  val essential: Boolean
