package com.histmersion
package web.kernel.map

import scala.scalajs.js.{native, Object as JsObject}

@native
trait GlLngLat extends JsObject:
  val lng: Double = native
  val lat: Double = native
