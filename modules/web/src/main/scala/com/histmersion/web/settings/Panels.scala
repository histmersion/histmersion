package com.histmersion
package web.settings

import api.kernel.style.Class
import web.explore.results.Sidebar
import web.kernel.markup.Classes
import web.kernel.request.{Loaded, Request}

import com.raquo.laminar.api.L.*

object Panels:
  def card(heading: String, contents: Modifier[HtmlElement]*): HtmlElement =
    sectionTag(Classes.of(Class.SettingsCard), h2(Classes.of(Class.PanelTitle), heading), contents)

  def read[I, O](heading: String, request: Request[I, O], asked: I)(show: O => HtmlElement): HtmlElement =
    card(
      heading,
      status(request.state)(_ => ""),
      child <-- request.state.map(_.shown).map(_.fold[HtmlElement](span())(show)),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        "Refresh",
        disabled <-- request.state.map(Sidebar.busy),
        onClick --> (_ => request.run(asked))
      ),
      onMountCallback(_ => request.run(asked))
    )

  def action[I, O](label: String, request: Request[I, O], asked: () => I)(say: O => String): HtmlElement =
    div(
      Classes.of(Class.Toolbar),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        label,
        disabled <-- request.state.map(Sidebar.busy),
        onClick --> (_ => request.run(asked()))
      ),
      status(request.state)(say)
    )

  def status[O](state: Signal[Loaded[O]])(say: O => String): HtmlElement =
    p(Classes.bound(state.map(Sidebar.statusClasses)), role := "status", child.text <-- state.map(Sidebar.line(say)))
