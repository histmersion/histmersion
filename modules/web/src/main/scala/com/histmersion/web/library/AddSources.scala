package com.histmersion
package web.library

import com.histmersion.web.{LibrarySection, MergeView, Route, RouteLink, UploadView}
import com.raquo.laminar.api.L.*
import org.scalajs.dom
import com.histmersion.lint.{tolerated, LintRule}

object AddSources:

  val ways: List[LibrarySection] = List(LibrarySection.Upload, LibrarySection.Doi, LibrarySection.Merge)

  private def calibreHint: HtmlElement =
    p(
      cls := "add-calibre muted",
      "A book in your Calibre library: run ",
      code("histmersion calibre import <id>"),
      " on the computer that holds it."
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def menu: HtmlElement =
    val open = Var(false)
    div(
      cls := "add-sources",
      documentEvents(_.onClick) --> { ev =>
        val t = ev.target.asInstanceOf[dom.Element]
        if open.now() && (t == null || t.closest(".add-sources") == null) then open.set(false)
      },
      documentEvents(_.onKeyDown) --> { ev => if ev.key == "Escape" && open.now() then open.set(false) },
      button(
        typ := "button",
        cls := "btn btn--primary add-sources-btn",
        idAttr := "add-sources-btn",
        aria.expanded <-- open.signal,
        aria.controls := "add-sources-menu",
        "Add sources ▾",
        onClick --> (_ => open.update(!_))
      ),
      div(
        cls := "add-sources-menu",
        idAttr := "add-sources-menu",
        cls("is-hidden") <-- open.signal.map(!_),
        ul(
          ways.map(w =>
            li(RouteLink(Route.Library(w), cls := "add-way", w.label.value, onClick --> (_ => open.set(false))))
          )
        ),
        calibreHint
      )
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def page(on: LibrarySection): HtmlElement =
    div(
      cls := "add-sources-page",
      RouteLink(
        Route.Library(LibrarySection.Sources),
        cls := "btn btn--ghost btn--sm add-back",
        "← Back to the library"
      ),
      h1(cls := "page-title", "Add sources"),
      navTag(
        cls := "page-tabs",
        aria.label := "Ways to add sources",
        ways.map(w =>
          RouteLink(
            Route.Library(w),
            cls := "page-tab",
            cls("on") := w == on,
            aria.current := (if w == on then "page" else "false"),
            w.label.value
          )
        )
      ),
      on match
        case LibrarySection.Upload => UploadView.pane
        case LibrarySection.Merge  => MergeView.pane
        case _                     => DoiForm.pane,
      calibreHint
    )
