package com.histmersion
package web.kernel.map

import scala.scalajs.js.Object as JsObject

trait ElevationTiles extends JsObject:
  val url: String
  val encoding: String
  val maxzoom: Double
  val worker: Boolean
