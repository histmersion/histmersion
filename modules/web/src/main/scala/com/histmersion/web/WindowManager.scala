package com.histmersion
package web

import hearth.kindlings.optics.syntax.*

import com.raquo.laminar.api.L.*
import com.histmersion.web.ui.Layout
import org.scalajs.dom
import org.scalajs.dom.document

import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import com.histmersion.api.UiLabels
import com.histmersion.api.Html
import com.histmersion.lint.{tolerated, LintRule}

object WindowManager:
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  private case class WinState(
      id: Int,
      key: WindowKey,
      title: UiLabels.Text,
      x: Double,
      y: Double,
      w: Double,
      h: Double,
      z: Int,
      minimized: Boolean
  )

  private val windows = Var[List[WinState]](Nil)

  private var shown = Map.empty[WindowKey, Int]

  private var openers = Map.empty[Int, dom.HTMLElement]
  private var nextId = 1
  private var nextZ = 100
  private var dragWin = Option.empty[Int]
  private var dragOx = 0.0
  private var dragOy = 0.0
  private var resizeWin = Option.empty[Int]
  private var resizeOx = 0.0
  private var resizeOy = 0.0
  private var resizeOw = 0.0
  private var resizeOh = 0.0

  def element: HtmlElement =
    div(
      cls := "wm-container",
      children <-- windows.signal.split(_.id) { (wid, initial, wSignal) =>
        renderWindow(initial, wSignal)
      },
      child <-- windows.signal.map { ws =>
        val mins = ws.filter(_.minimized)
        if mins.isEmpty then emptyNode
        else
          div(
            cls := "wm-taskbar",
            mins.map { w =>
              button(
                cls := "btn btn--sm wm-taskbar-btn",
                w.title,
                onClick --> { _ => restore(w.id) }
              )
            }
          )
      }
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def open(key: WindowKey): Unit =
    Route.ofWindow(key) match
      case Some(page) => Router.go(page)
      case None       => openWindow(key)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def openWindow(key: WindowKey): Unit =
    shown.get(key) match
      case Some(wid) =>
        focus(wid)
        if windows.now().find(_.id == wid).exists(_.minimized) then restore(wid)
      case None =>
        val wid = nextId; nextId += 1
        nextZ += 1
        val vw = dom.window.innerWidth
        val vh = dom.window.innerHeight
        val (w0, h0) = key match
          case WindowKey.Merge =>
            (
              math.min(Layout.mergeWindowMaxWidth.value, vw * 0.94),
              math.min(vh * 0.88, Layout.mergeWindowMaxHeight.value)
            )
          case _ => (math.min(Layout.windowMaxWidth.value, vw * 0.7), math.min(vh * 0.75, Layout.windowMaxHeight.value))
        val offset = ((wid - 1) % Layout.windowCascadeSlots.value) * Layout.windowCascadeOffset.value
        val beside =
          if Viewport.narrowNow || key == WindowKey.Merge then 0.0 else ResultsPanel.width.now().value.toDouble
        val x0 =
          math.max(if key == WindowKey.Merge then 8 else 20, math.min((vw - beside - w0) / 2 + offset, vw - w0 - 8))
        val y0 = math.max(20, (if key == WindowKey.Merge then 30 else 60) + offset)
        val ws = WinState(wid, key, key.initialTitle, x0, y0, w0, h0, nextZ, minimized = false)
        shown += key -> wid
        dom.document.activeElement match
          case el: dom.HTMLElement if el ne dom.document.body => openers += wid -> el
          case _                                              => ()
        windows.update(_ :+ ws)
        if !UiState.open.now().contains(key) then UiState.set(UiState.open := UiState.open.now() :+ key)()
        dom.window.setTimeout(() => loadContent(wid, key), 0)

  def followState(): Unit =
    val _ = UiState.open.signal.foreach(sync)(using unsafeWindowOwner)

  private def sync(keys: List[WindowKey]): Unit =
    val (toClose, toOpen) = reconcile(shown.keys.toList, keys.filter(Route.ofWindow(_).isEmpty))
    toClose.flatMap(shown.get).foreach(closeWin(_))
    toOpen.foreach(openWindow)

  private[web] def reconcile(open: List[WindowKey], wanted: List[WindowKey]): (List[WindowKey], List[WindowKey]) =
    (open.filterNot(wanted.contains), wanted.filterNot(open.contains).distinct)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def retitle(key: WindowKey, title: UiLabels.Text): Unit =
    Route.ofItem(key).foreach(Router.retitle(_, title))
    shown
      .get(key)
      .foreach(wid =>
        windows.update(_.map(w => if w.id == wid && w.title != title then w.modify(_.title).setTo(title) else w))
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def close(key: WindowKey): Unit = shown.get(key).foreach(closeWin(_))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def reload(key: WindowKey): Unit = windows.now().find(_.key == key).foreach(w => loadContent(w.id, key))

  def closeAll(): Unit =
    shown = Map.empty
    openers = Map.empty
    contents.values.foreach(_.cancel())
    contents.clear()
    windows.set(Nil)
    UiState.set(UiState.open := Nil)()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def loadContent(wid: Int, key: WindowKey, extraParams: Map[String, String] = Map.empty): Unit =
    key match
      case WindowKey.Source(_) | WindowKey.Article(_) =>
        val id = key.subject.getOrElse("")
        val fetchUrl = buildUrl(key, fragment = true, extraParams)
        val request = contents.getOrElseUpdate(wid, Request[String]())
        request.askThen(ApiClient.fetchHtml(ApiClient.Url(fetchUrl))) {
          case Loaded.Ready(page) => showContent(wid, key, page)
          case failed             =>
            val contentEl = document.getElementById(s"wm-content-$wid")
            val said = ErrorLine.said(failed)
            if contentEl != null && said.nonEmpty then HtmlSink.append(contentEl, ErrorLine.markup(said))
        }
      case _ => ()

  private val contents = scala.collection.mutable.Map.empty[Int, Request[String]]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def showContent(wid: Int, key: WindowKey, page: String): Unit =
    val contentEl = document.getElementById(s"wm-content-$wid")
    if contentEl != null then
      HtmlSink.replace(contentEl, Html.sanitize(page))
      val titleEl = contentEl.querySelector("h1, h2")
      val title = if titleEl != null then UiLabels.Text(titleEl.textContent.trim) else key.initialTitle
      windows.update(_.map(w => if w.id == wid then w.modify(_.title).setTo(title) else w))
      if !contentEl.hasAttribute(WiredAttr) then
        contentEl.setAttribute(WiredAttr, "")
        wireLinks(wid, contentEl)
        InPage.wire(contentEl)

  private val WiredAttr = "data-wired"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private[web] def filterHash(href: String): Option[UiState.UrlHash] =
    Option(href)
      .map(_.trim)
      .filter(h => (h.startsWith("/#") || h.startsWith("#")) && h.contains("="))
      .map(h => UiState.UrlHash(h.dropWhile(_ != '#')))

  private def wireLinks(wid: Int, root: dom.Element): Unit =
    root.addEventListener(
      "click",
      { (ev: dom.MouseEvent) =>
        val anchor = Option(ev.target.asInstanceOf[dom.Element].closest("a")).filter(_ => Router.plain(ev))
        anchor.foreach { a =>
          val raw = Option(a.getAttribute("href")).getOrElse("")
          filterHash(raw).foreach { h =>
            ev.preventDefault()
            UiState.addHash(h)
          }
          val m = """^/(source|article)/([a-z0-9_.-]+)(?:\?(.*))?$""".r.findFirstMatchIn(raw)
          m.foreach { mm =>
            ev.preventDefault()
            val linkId = mm.group(2)
            val target = WindowKey.Article.Slug.inPath(raw) match
              case Some(slug) => WindowKey.Article(slug)
              case None       => WindowKey.Source(WindowKey.Source.Citekey(linkId))
            val qs = Option(mm.group(3)).getOrElse("")
            val params = new dom.URLSearchParams(qs)
            val paramsMap = scala.collection.mutable.Map.empty[String, String]
            params.forEach { (value, key) => paramsMap(key) = value }
            if windows.now().find(_.id == wid).exists(_.key == target) then loadContent(wid, target, paramsMap.toMap)
            else open(target)
          }
          if m.isEmpty && !ev.defaultPrevented then
            Route.parse(raw.takeWhile(c => c != '?' && c != '#')).filterNot(_.serverPage).foreach { r =>
              ev.preventDefault()
              Route.window(r).fold(Router.goHref(raw.takeWhile(_ != '#')))(open)
            }
        }
      }
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def buildUrl(key: WindowKey, fragment: Boolean, extra: Map[String, String] = Map.empty): String =
    val base = key.pageHref.getOrElse("/")
    val params = new dom.URLSearchParams("")
    if fragment then params.set("fragment", "true")
    extra.foreach((k, v) => if k != "fragment" then params.set(k, v))
    val qs = params.toString
    base + (if qs.nonEmpty then "?" + qs else "")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private def sourceActions(ck: WindowKey.Source.Citekey): HtmlElement =
    div(
      cls := "wm-actions",
      button(
        typ := "button",
        cls := "btn btn--ghost btn--sm wm-graph-btn",
        title := "Citation graph",
        Icon(Icon.Graph),
        span("Graph"),
        onClick --> (_ => open(WindowKey.Graph(ck)))
      ),
      WriteButton(Icon.Edit, "Edit", "Edit this source's metadata", () => open(WindowKey.EditSource(ck)))
    )

  private def focus(wid: Int): Unit =
    nextZ += 1
    windows.update(_.map(w => if w.id == wid then w.modify(_.z).setTo(nextZ) else w))

  private def restore(wid: Int): Unit =
    nextZ += 1
    windows.update(_.map(w => if w.id == wid then w.modify(_.minimized).setTo(false).modify(_.z).setTo(nextZ) else w))

  private def minimize(wid: Int): Unit =
    windows.update(_.map(w => if w.id == wid then w.modify(_.minimized).setTo(true) else w))

  private def closeWin(wid: Int, returnFocus: Boolean = false): Unit =
    val key = shown.collectFirst { case (k, id) if id == wid => k }
    key.foreach(k => shown -= k)
    val opener = openers.get(wid)
    openers -= wid
    contents.remove(wid).foreach(_.cancel())
    windows.update(_.filterNot(_.id == wid))
    key.foreach(k => UiState.set(UiState.open := UiState.open.now().filterNot(_ == k))())
    if returnFocus then opener.filter(el => el.isConnected && el.closest(s"#wm-$wid") == null).foreach(_.focus())

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final private[web] case class Stacked(id: Int, z: Int, minimized: Boolean)

  private[web] def escapeTarget(ws: List[Stacked], focused: Option[Int]): Option[Int] =
    val showing = ws.filterNot(_.minimized)
    focused.filter(f => showing.exists(_.id == f)).orElse(showing.maxByOption(_.z).map(_.id))

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  private[web] def escapeIsOurs(
      key: String,
      modified: Boolean,
      taken: Boolean,
      typing: Boolean,
      dropdownOpen: Boolean
  ): Boolean =
    key == "Escape" && !modified && !taken && !typing && !dropdownOpen

  private val TextInputs = Set(
    "text",
    "search",
    "email",
    "url",
    "tel",
    "password",
    "number",
    "date",
    "datetime-local",
    "month",
    "week",
    "time",
    ""
  )

  private[web] def typingIn(target: dom.EventTarget): Boolean = target match
    case i: dom.HTMLInputElement =>
      TextInputs(Option(i.getAttribute("type")).getOrElse("").toLowerCase(java.util.Locale.ROOT))
    case _: dom.HTMLTextAreaElement | _: dom.HTMLSelectElement => true
    case el: dom.HTMLElement                                   => el.isContentEditable
    case _                                                     => false

  private def dropdownOpen: Boolean =
    dom.document.querySelector("[role=combobox][aria-expanded=true]") != null

  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def installKeys(): Unit =
    dom.window.addEventListener(
      "keydown",
      { (e: dom.KeyboardEvent) =>
        val modified = e.metaKey || e.ctrlKey || e.altKey || e.shiftKey
        if escapeIsOurs(e.key, modified, e.defaultPrevented, typingIn(e.target), dropdownOpen) then
          val focused = Option(dom.document.activeElement)
            .flatMap(el => Option(el.closest(".wm-window")))
            .flatMap(_.id.stripPrefix("wm-").toIntOption)
          escapeTarget(windows.now().map(w => Stacked(w.id, w.z, w.minimized)), focused).foreach { wid =>
            e.preventDefault()
            closeWin(wid, returnFocus = true)
          }
      }
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def renderWindow(initial: WinState, wSignal: Signal[WinState]): HtmlElement =
    val wid = initial.id
    div(
      cls := "wm-window",
      idAttr := s"wm-$wid",
      cls("minimized") <-- wSignal.map(_.minimized),
      styleAttr <-- wSignal.map(w => s"--wx:${w.x}px;--wy:${w.y}px;--ww:${w.w}px;--wh:${w.h}px;--wz:${w.z}"),
      onPointerDown --> { _ => focus(wid) },
      div(
        cls := "wm-titlebar",
        onPointerDown --> { ev =>
          ev.preventDefault()
          val cur = windows.now().find(_.id == wid)
          cur.foreach { w =>
            dragWin = Some(wid)
            dragOx = ev.clientX - w.x
            dragOy = ev.clientY - w.y
          }
          ev.target.asInstanceOf[dom.HTMLElement].setPointerCapture(ev.pointerId)
        },
        onPointerMove --> { ev =>
          dragWin.filter(_ == wid).foreach { _ =>
            val nx = math.max(0, ev.clientX - dragOx)
            val ny = math.max(0, ev.clientY - dragOy)
            windows.update(_.map(ww => if ww.id == wid then ww.modify(_.x).setTo(nx).modify(_.y).setTo(ny) else ww))
          }
        },
        onPointerUp --> { ev =>
          if dragWin.contains(wid) then
            dragWin = None
            ev.target.asInstanceOf[dom.HTMLElement].releasePointerCapture(ev.pointerId)
        },
        span(cls := "wm-title", title := initial.key.wire, child.text <-- wSignal.map(_.title.value)),
        div(
          cls := "wm-buttons",
          button(
            typ := "button",
            cls := "btn btn--bare btn--icon btn--sm wm-btn",
            "−",
            title := "Minimize",
            onClick.stopPropagation --> { _ => minimize(wid) }
          ),
          initial.key.pageHref.map(h =>
            a(
              cls := "btn btn--bare btn--icon btn--sm wm-btn wm-newtab",
              href := h,
              target := "_blank",
              "↗",
              title := "Open in new tab"
            )
          ),
          button(
            typ := "button",
            cls := "btn btn--bare btn--icon btn--sm wm-btn wm-close",
            "✕",
            title := "Close (Escape)",
            onClick.stopPropagation --> { _ => closeWin(wid, returnFocus = true) }
          )
        )
      ),
      initial.key match
        case WindowKey.Source(ck)    => sourceActions(ck)
        case WindowKey.Article(slug) => ManagersView.articleActions(slug)
        case _                       => emptyNode,
      initial.key match
        case WindowKey.Graph(ck) =>
          div(cls := "wm-content wm-graph", idAttr := s"wm-content-$wid", GraphPanel.element(ck))
        case WindowKey.EditSource(ck) => div(cls := "wm-content", idAttr := s"wm-content-$wid", SourceEditor(ck))
        case WindowKey.ApiKey         => div(cls := "wm-content", idAttr := s"wm-content-$wid", Auth.keyPane)
        case WindowKey.Run(id)        => div(cls := "wm-content", idAttr := s"wm-content-$wid", RunsView.runPane(id))
        case WindowKey.Goal(slug)  => div(cls := "wm-content", idAttr := s"wm-content-$wid", GoalsView.goalPane(slug))
        case WindowKey.Manager(id) =>
          div(cls := "wm-content", idAttr := s"wm-content-$wid", ManagersView.managerPane(id))
        case _ => div(cls := "wm-content modal-content", idAttr := s"wm-content-$wid"),
      div(
        cls := "wm-resize-handle",
        onPointerDown --> { ev =>
          ev.preventDefault()
          ev.stopPropagation()
          val cur = windows.now().find(_.id == wid)
          cur.foreach { w =>
            resizeWin = Some(wid)
            resizeOx = ev.clientX
            resizeOy = ev.clientY
            resizeOw = w.w
            resizeOh = w.h
          }
          ev.target.asInstanceOf[dom.HTMLElement].setPointerCapture(ev.pointerId)
        },
        onPointerMove --> { ev =>
          resizeWin.filter(_ == wid).foreach { _ =>
            val nw = math.max(Layout.windowMinWidth.value, resizeOw + (ev.clientX - resizeOx))
            val nh = math.max(Layout.windowMinHeight.value, resizeOh + (ev.clientY - resizeOy))
            windows.update(_.map(ww => if ww.id == wid then ww.modify(_.w).setTo(nw).modify(_.h).setTo(nh) else ww))
          }
        },
        onPointerUp --> { ev =>
          if resizeWin.contains(wid) then
            resizeWin = None
            ev.target.asInstanceOf[dom.HTMLElement].releasePointerCapture(ev.pointerId)
        }
      )
    )
