package com.histmersion
package web

import com.histmersion.api.instance.UiConfig
import com.raquo.laminar.api.L.*
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.Api
import com.histmersion.api.instance.UiNotices
import com.histmersion.api.catalogue.Year
import com.histmersion.lint.{tolerated, LintRule}

object MobileChrome:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)
  type SpanLabel = SpanLabel.T
  object SpanLabel extends Newtype[String, Pure]

  enum Drawer(val edge: Edge):
    case Filters extends Drawer(Edge.Left)
    case MapTools extends Drawer(Edge.Right)

  enum Edge:
    case Left, Right

  val SwipeMinPx = 40.0
  val SwipeRatio = 1.5

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def swipesIn(edge: Edge, dx: Double, dy: Double): Boolean =
    horizontal(dx, dy) && (edge match
      case Edge.Left  => dx > 0
      case Edge.Right => dx < 0)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def swipesOut(edge: Edge, dx: Double, dy: Double): Boolean =
    horizontal(dx, dy) && (edge match
      case Edge.Left  => dx < 0
      case Edge.Right => dx > 0)

  private def horizontal(dx: Double, dy: Double) =
    math.abs(dx) >= SwipeMinPx && math.abs(dx) > SwipeRatio * math.abs(dy)

  def hiddenFilterCount(chips: List[UiState.ActiveChip]): Int = chips.count(_.key != UiState.q.key)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def timelineOpenIn(mode: Viewport.Mode): Boolean = mode == Viewport.Mode.Tablet

  val drawer: Var[Option[Drawer]] = Var(None)

  val timelineOpen: Var[Boolean] = Var(false)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def open(d: Drawer): Unit = drawer.set(Some(d))
  def close(): Unit = drawer.set(None)
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def toggle(d: Drawer): Unit = drawer.update(cur => if cur.contains(d) then None else Some(d))

  def rootClasses: Modifier[HtmlElement] = List(
    cls("drawer-filters") <-- drawer.signal.map(_.contains(Drawer.Filters)),
    cls("drawer-maptools") <-- drawer.signal.map(_.contains(Drawer.MapTools)),
    cls("timeline-open") <-- timelineOpen.signal
  )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def bar(config: UiConfig): HtmlElement =
    val hidden = UiState.signal.map(_ => hiddenFilterCount(UiState.activeChips()))
    div(
      cls := "mobile-bar",
      button(
        typ := "button",
        cls := "btn btn--icon btn--toggle mb-btn mb-filters",
        aria.label := "filters",
        aria.expanded <-- drawer.signal.map(_.contains(Drawer.Filters)),
        title := "filters",
        "☰",
        child.maybe <-- hidden.map(n => Option.when(n > 0)(span(cls := "mb-badge", n.toString))),
        onClick --> (_ => toggle(Drawer.Filters))
      ),
      input(
        typ := "search",
        cls := "field mb-search",
        placeholder := "search…",
        aria.label := "search",
        controlled(
          value <-- UiState.q.signal.map(_.getOrElse("")),
          onInput.mapToValue --> (v => UiState.setSearch(Api.Search.Text(v)))
        ),
        onKeyDown --> { e => if e.key == "Enter" then e.target.asInstanceOf[dom.HTMLElement].blur() }
      ),
      button(
        typ := "button",
        cls := "btn btn--toggle mb-btn mb-timeline",
        aria.label := "timeline",
        aria.expanded <-- timelineOpen.signal,
        title <-- timelineOpen.signal.map(o => if o then "hide the timeline" else "show the timeline"),
        cls("active") <-- timelineOpen.signal,
        span(cls := "mb-span", child.text <-- spanLabel(config).map(_.value)),
        onClick --> (_ => timelineOpen.update(!_))
      ),
      button(
        typ := "button",
        cls := "btn btn--icon btn--toggle mb-btn mb-maptools",
        aria.label := "map layers and tools",
        title := "map layers and tools",
        aria.expanded <-- drawer.signal.map(_.contains(Drawer.MapTools)),
        cls("has-news") <-- Notices.anyFresh(b => b != UiNotices.Board.Approvals || RunsView.enabled.now().enabled),
        Icon(Icon.Layers),
        onClick --> (_ => toggle(Drawer.MapTools))
      )
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def spanLabel(config: UiConfig): Signal[SpanLabel] =
    UiState.from.signal.combineWith(UiState.to.signal).map { (a, b) =>
      SpanLabel(
        Fmt
          .periodStr(Year(a.getOrElse(config.time.defaultFrom.value)), Year(b.getOrElse(config.time.defaultTo.value)))
          .value
      )
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def drawerHead(name: Name): HtmlElement =
    div(
      cls := "drawer-head",
      span(cls := "drawer-title", name),
      button(
        typ := "button",
        cls := "btn btn--bare btn--icon drawer-close",
        aria.label := shown"close $name",
        "✕",
        onClick --> (_ => close())
      )
    )

  def scrim: HtmlElement =
    div(cls := "drawer-scrim", cls("shown") <-- drawer.signal.map(_.isDefined), onClick --> (_ => close()))

  def edges: List[HtmlElement] = List(edgeStrip(Edge.Left, Drawer.Filters), edgeStrip(Edge.Right, Drawer.MapTools))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def edgeStrip(edge: Edge, d: Drawer): HtmlElement =
    var gesture = Option.empty[(Double, Double, Double)]
    div(
      cls := s"edge-grab edge-${edge.toString.toLowerCase}",
      aria.hidden := true,
      onPointerDown --> { e =>
        if e.isPrimary && e.button == 0 then
          gesture = Some((e.pointerId, e.clientX, e.clientY))
          e.target.asInstanceOf[dom.HTMLElement].setPointerCapture(e.pointerId)
      },
      onPointerUp --> { e =>
        gesture.filter(_._1 == e.pointerId).foreach { (_, x0, y0) =>
          gesture = None
          if swipesIn(edge, e.clientX - x0, e.clientY - y0) then open(d)
        }
      },
      onPointerCancel --> { e => if gesture.exists(_._1 == e.pointerId) then gesture = None }
    )

  def install(): Unit =
    Viewport.modeSignal.foreach(m => timelineOpen.set(timelineOpenIn(m)))(using unsafeWindowOwner)
    var gesture = Option.empty[(Double, Drawer, Double, Double)]
    def drawerAt(t: dom.EventTarget): Option[Drawer] = t match
      case el: dom.Element =>
        if el.closest("input, textarea, select, button, a, [contenteditable], [role=slider], .year-range") != null then
          None
        else if el.closest(".fbar") != null then Some(Drawer.Filters)
        else if el.closest(".viewport-toggle") != null then Some(Drawer.MapTools)
        else None
      case _ => None
    dom.document.addEventListener(
      "pointerdown",
      (e: dom.PointerEvent) =>
        if e.isPrimary then
          gesture =
            if Viewport.narrowNow && e.button == 0 && !e.defaultPrevented then
              drawerAt(e.target).filter(drawer.now().contains).map(d => (e.pointerId, d, e.clientX, e.clientY))
            else None
    )
    dom.document.addEventListener(
      "pointerup",
      (e: dom.PointerEvent) =>
        gesture.filter(_._1 == e.pointerId).foreach { (_, d, x0, y0) =>
          gesture = None
          if drawer.now().contains(d) && swipesOut(d.edge, e.clientX - x0, e.clientY - y0) then close()
        }
    )
    dom.document.addEventListener(
      "pointercancel",
      (e: dom.PointerEvent) => if gesture.exists(_._1 == e.pointerId) then gesture = None
    )
    dom.document.addEventListener(
      "keydown",
      { (e: dom.KeyboardEvent) =>
        // the drawer takes this Escape, not the window manager (which runs after, on `window`) — unless a
        // panel opened inside the drawer (the map options) is open: that Escape is the panel's alone
        val panelOpen = dom.document.querySelector(".viewport-toggle [role=dialog]:not(.is-hidden)") != null
        if e.key == "Escape" && !e.defaultPrevented && drawer.now().isDefined && !panelOpen then
          e.preventDefault()
          close()
      }
    )
