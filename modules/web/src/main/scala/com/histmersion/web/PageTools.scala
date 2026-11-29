package com.histmersion
package web

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import com.histmersion.lint.{tolerated, LintRule}

object PageTools:
  val StorageKey = "histmersion.pageWidth"
  val WideClass = "page-wide"

  private val width = Var(PageWidth.Reading)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def apply(w: PageWidth): Unit =
    width.set(w)
    Option(dom.document.body).foreach(b =>
      if w == PageWidth.Wide then b.classList.add(WideClass) else b.classList.remove(WideClass)
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def choose(w: PageWidth): Unit =
    if w == PageWidth.Reading then Store.Browser.remove(StorageKey) else Store.Browser.put(StorageKey, w.wire.value)
    apply(w)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def install(): Unit =
    apply(PageWidth.fromWire(PageWidth.Wire(Store.Browser.get(StorageKey).orNull)))
    Option(dom.document.getElementById("page-content")).foreach { content =>
      val holder = dom.document.createElement("div")
      content.parentNode.insertBefore(holder, content)
      val _ = render(holder, element)
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def element: HtmlElement =
    div(
      cls := "page-tools toolbar",
      role := "toolbar",
      aria.label := "Page",
      div(
        cls := "btn-group",
        role := "group",
        aria.label := "Text width",
        PageWidth.values.toList.map(w =>
          button(
            typ := "button",
            cls := "btn btn--toggle btn--sm page-width-btn",
            dataAttr("width") := w.wire.value,
            aria.pressed <-- width.signal.map(x => (x == w).toString),
            w.label,
            onClick --> (_ => choose(w))
          )
        )
      ),
      div(cls := "btn-group", Theme.toggle.amend(cls := "page-theme-btn"))
    )
