package com.histmersion
package web.kernel.map

import scala.scalajs.js.{native, Any as JsAny, Object as JsObject}

@native
trait GlEvent extends JsObject:
  val point: JsAny = native
  val features: JsAny = native
  val lngLat: GlLngLat = native
