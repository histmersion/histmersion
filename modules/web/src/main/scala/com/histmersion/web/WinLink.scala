package com.histmersion
package web

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import org.scalajs.dom.window
import com.histmersion.lint.{tolerated, LintRule}

object WinLink:
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def apply(key: WindowKey, mods: Modifier[HtmlElement]*): HtmlElement =
    a(
      cls := "link-btn",
      href := Route.hrefOf(key),
      mods,
      onClick --> { ev =>
        if Router.plain(ev) then { ev.preventDefault(); ev.stopPropagation(); WindowManager.open(key) }
      }
    )
