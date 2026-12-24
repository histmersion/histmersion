package com.histmersion
package web.kernel.map

import scala.scalajs.js.{native, Object as JsObject}

@native
trait GlHandler extends JsObject:
  def enable(): Unit = native
  def disable(): Unit = native
