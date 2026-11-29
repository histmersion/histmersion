package com.histmersion
package web.map.maplibre

import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.*

@js.native
@JSGlobal("maplibregl")
object MapLibre extends js.Object:
  def addProtocol(name: String, load: js.Function2[js.Dynamic, js.Dynamic, js.Promise[js.Dynamic]]): Unit = js.native
