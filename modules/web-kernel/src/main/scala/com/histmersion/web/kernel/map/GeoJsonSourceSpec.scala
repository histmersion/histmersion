package com.histmersion
package web.kernel.map

import scala.scalajs.js.{Any as JsAny, Object as JsObject}

trait GeoJsonSourceSpec extends JsObject:
  val `type`: String
  val data: JsAny
