package com.histmersion
package web

import com.raquo.laminar.api.L.*

import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

object WriteButton:
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def apply(icon: Icon, label: String, tip: String, action: () => Unit): HtmlElement =
    button(
      typ := "button",
      cls := "btn btn--ghost",
      cls("locked") <-- Auth.writable.map(!_),
      title <-- Auth.writable.map(w => if w then tip else s"$tip — enter the API key first"),
      Icon(icon),
      span(label),
      onClick --> { _ => if Auth.writableNow then action() else WindowManager.open(WindowKey.ApiKey) }
    )
