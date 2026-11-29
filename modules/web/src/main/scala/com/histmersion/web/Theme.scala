package com.histmersion
package web

import com.histmersion.web.ui.ThemeTokens
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Dom, "keeps the theme choice in localStorage and on the html element")
object Theme:
  val StorageKey = "histmersion.theme"
  val Attribute = "data-theme"
  private val DarkQuery = "(prefers-color-scheme: dark)"

  private val chosen = Var(ThemeChoice.System)

  val choice: Signal[ThemeChoice] = chosen.signal

  private val tick = Var(0)

  val changes: EventStream[Unit] = tick.signal.changes.mapToUnit

  private var installed = false

  def install(): Unit =
    if !installed then
      installed = true
      apply(ThemeChoice.fromWire(Store.Browser.get(StorageKey).orNull))
      Try {
        dom.window.addEventListener(
          "storage",
          (e: dom.StorageEvent) => if e.key == StorageKey then apply(ThemeChoice.fromWire(e.newValue))
        )
      }
      if js.typeOf(dom.window.asInstanceOf[js.Dynamic].matchMedia) == "function" then
        Try(dom.window.matchMedia(DarkQuery)).toOption.filter(_ != null).foreach { mq =>
          val listener: js.Function1[js.Dynamic, Unit] = _ => if chosen.now() == ThemeChoice.System then changed()
          val d = mq.asInstanceOf[js.Dynamic]
          if js.typeOf(d.addEventListener) == "function" then d.addEventListener("change", listener)
          else d.addListener(listener)
        }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def choose(c: ThemeChoice): Unit =
    if c == ThemeChoice.System then Store.Browser.remove(StorageKey) else Store.Browser.put(StorageKey, c.wire.value)
    apply(c)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def apply(c: ThemeChoice): Unit =
    Try(dom.document.documentElement.setAttribute(Attribute, c.wire.value))
    chosen.set(c)
    changed()

  private def changed(): Unit =
    ThemeTokens.refresh()
    tick.update(_ + 1)

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def toggle: HtmlElement =
    button(
      typ := "button",
      cls := "btn btn--ghost btn--icon theme-btn",
      dataAttr("theme-choice") <-- choice.map(_.wire.value),
      aria.label <-- choice.map(c => ThemeChoice.tooltip(c).value),
      title <-- choice.map(c => ThemeChoice.tooltip(c).value),
      child <-- choice.map(c => Icon(c.icon)),
      span(cls := "theme-label", child.text <-- choice.map(_.label.value)),
      onClick --> (_ => choose(ThemeChoice.next(chosen.now())))
    )
