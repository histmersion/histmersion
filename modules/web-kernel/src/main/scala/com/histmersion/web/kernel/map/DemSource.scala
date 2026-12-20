package com.histmersion
package web.kernel.map

import scala.scalajs.js.{native, Any as JsAny, Object as JsObject}
import scala.scalajs.js.annotation.JSGlobal

@native
@JSGlobal("mlcontour.DemSource")
class DemSource(val options: ElevationTiles) extends JsObject:
  def setupMaplibre(library: JsAny): Unit = native
  def contourProtocolUrl(options: JsAny): String = native
