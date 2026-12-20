package com.histmersion
package web.kernel.map

import scala.scalajs.js.{Any as JsAny, Function2 as JsFunction2, Object as JsObject}

trait StyleOptions extends JsObject:
  val diff: Boolean
  val transformStyle: JsFunction2[JsAny, JsAny, JsAny]
