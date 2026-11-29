package com.histmersion
package web

import com.raquo.laminar.api.L.*

import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

object LayerToggle:
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def apply(icon: Icon, label: String, on: Signal[Boolean], set: Boolean => Unit): HtmlElement =
    button(
      typ := "button",
      cls := "btn btn--toggle",
      aria.pressed <-- on.map(_.toString),
      title := label,
      Icon(icon),
      span(label),
      onClick.compose(_.sample(on)) --> (current => set(!current))
    )
