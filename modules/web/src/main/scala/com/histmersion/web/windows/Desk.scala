package com.histmersion
package web.windows

import api.kernel.style.{Class, Token}
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.markup.Classes
import web.kernel.route.HashState

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{
  document,
  window,
  EventTarget,
  HTMLElement,
  HTMLInputElement,
  HTMLSelectElement,
  HTMLTextAreaElement,
  KeyboardEvent,
  PointerEvent
}

final class Desk(hash: HashState[UiState], contents: WindowKey => HtmlElement):
  private val windows: Var[Windows] = Var(Windows.none(Desk.viewport()).reconciled(hash.now().open))
  private val gesture: Var[Option[Desk.Gesture]] = Var(None)
  private val captions: Var[Map[WindowKey, WindowKey.Caption]] = Var(Map.empty)
  private val openers: Var[Map[WindowKey, HTMLElement]] = Var(Map.empty)
  private val raised: EventBus[WindowKey] = new EventBus[WindowKey]

  val current: Signal[Windows] = windows.signal

  def open(key: WindowKey): Unit =
    document.activeElement match
      case opener: HTMLElement if !windows.now().keys.contains(key) => openers.update(_.updated(key, opener))
      case _                                                        => ()
    change(_.open(key))
    raised.emit(key)

  def close(key: WindowKey): Unit = change(_.close(key))

  def retitle(key: WindowKey, title: WindowKey.Caption): Unit =
    if windows.now().keys.contains(key) then captions.update(_.updated(key, title))

  private def caption(key: WindowKey): Signal[String] =
    captions.signal.map(_.get(key).fold(key.title)(summon[DomValue[WindowKey.Caption]].write))

  private def change(step: Windows => Windows): Unit =
    val changed = step(windows.now())
    windows.set(changed)
    retainCaptions()
    hash.update(_.showing(changed.keys))

  private def retainCaptions(): Unit =
    captions.update(_.filter((key, _) => windows.now().keys.contains(key)))

  def element: HtmlElement =
    div(
      Classes.of(Class.WmContainer),
      hash.current.map(_.open) --> { open => windows.update(_.reconciled(open)); retainCaptions() },
      windowEvents(_.onResize) --> (_ => windows.update(_.within(Desk.viewport()))),
      documentEvents(_.onKeyDown).filter(Desk.closes) --> (_ => windows.now().uppermost.foreach(close)),
      children <-- windows.signal.map(_.placed).split(_.key)((key, _, placed) => frame(key, placed))
    )

  def taskBar: HtmlElement =
    div(
      Classes.of(Class.WmTaskbar),
      Classes.when(windows.signal.map(_.minimised.isEmpty), Class.IsHidden),
      aria.label := "Minimised windows",
      children <-- windows.signal.map(_.minimised).split(_.key)((key, _, _) => restoring(key))
    )

  private def restoring(key: WindowKey): HtmlElement =
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.WmTaskbarBtn),
      child.text <-- caption(key),
      title := key.wire,
      onClick --> (_ => change(_.restore(key)))
    )

  private def frame(key: WindowKey, placed: Signal[Windows.Placed]): HtmlElement =
    sectionTag(
      Classes.of(Class.WmWindow),
      Classes.when(placed.map(_.shown == Windows.Shown.Minimised), Class.IsMinimised),
      role := "dialog",
      tabIndex := -1,
      aria.label <-- caption(key),
      inContext(element =>
        Seq(
          placed --> (shown => Desk.place(element.ref, shown)),
          raised.events.filter(_ == key) --> (_ => element.ref.focus()),
          onMountUnmountCallback(
            mount = _ => if openers.now().contains(key) then element.ref.focus(),
            unmount = _ =>
              openers.now().get(key).filter(_.isConnected).foreach(_.focus())
              openers.update(_ - key)
          )
        )
      ),
      onPointerDown --> (_ => change(_.focus(key))),
      titleBar(key, placed),
      div(Classes.of(Class.WmContent), contents(key)),
      handle(key, placed, Desk.Gesture.Kind.Resize, Class.WmResizeHandle)
    )

  private def titleBar(key: WindowKey, placed: Signal[Windows.Placed]): HtmlElement =
    div(
      Classes.of(Class.WmTitlebar),
      dragging(key, placed, Desk.Gesture.Kind.Move),
      span(Classes.of(Class.WmTitle), title := key.wire, child.text <-- caption(key)),
      div(
        Classes.of(Class.WmButtons),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon, Class.BtnSm),
          title := "Minimise",
          aria.label := "Minimise",
          "−",
          onPointerDown.stopPropagation --> (_ => ()),
          onClick.stopPropagation --> (_ => change(_.minimise(key)))
        ),
        key.page.fold(emptyNode)(address =>
          a(
            Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon, Class.BtnSm),
            href := address,
            target := "_blank",
            rel := "noopener",
            title := "Open in a new tab",
            aria.label := "Open in a new tab",
            "↗",
            onPointerDown.stopPropagation --> (_ => ())
          )
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon, Class.BtnSm, Class.WmClose),
          title := "Close (Escape)",
          aria.label := "Close",
          "✕",
          onPointerDown.stopPropagation --> (_ => ()),
          onClick.stopPropagation --> (_ => close(key))
        )
      )
    )

  private def handle(
      key: WindowKey,
      placed: Signal[Windows.Placed],
      kind: Desk.Gesture.Kind,
      look: Class
  ): HtmlElement =
    div(Classes.of(look), dragging(key, placed, kind))

  private def dragging(key: WindowKey, placed: Signal[Windows.Placed], kind: Desk.Gesture.Kind): Modifier[HtmlElement] =
    inContext { element =>
      Seq(
        onPointerDown.compose(_.withCurrentValueOf(placed)) --> { (event, shown) =>
          event.preventDefault()
          element.ref.setPointerCapture(event.pointerId)
          gesture.set(Some(Desk.Gesture(key, kind, shown.frame, Desk.pointer(event))))
        },
        onPointerMove --> { event =>
          gesture.now().filter(_.key == key).foreach(started => change(started.applied(Desk.pointer(event))))
        },
        onPointerUp --> { event =>
          if gesture.now().exists(_.key == key) then
            gesture.set(None)
            element.ref.releasePointerCapture(event.pointerId)
        },
        onPointerCancel --> (_ => if gesture.now().exists(_.key == key) then gesture.set(None)),
        lostPointerCapture --> (_ => if gesture.now().exists(_.key == key) then gesture.set(None))
      )
    }

object Desk:
  final case class Pointer(x: Px, y: Px) derives CanEqual

  final case class Gesture(key: WindowKey, kind: Gesture.Kind, start: Windows.Frame, from: Pointer) derives CanEqual:
    def applied(to: Pointer): Windows => Windows =
      val dx = to.x - from.x
      val dy = to.y - from.y
      kind match
        case Gesture.Kind.Move   => _.moveTo(key, left = start.left + dx, top = start.top + dy)
        case Gesture.Kind.Resize => _.resizeTo(key, width = start.width + dx, height = start.height + dy)

  object Gesture:
    enum Kind derives CanEqual:
      case Move, Resize

  def pointer(event: PointerEvent): Pointer = Pointer(x = Px.of(event.clientX), y = Px.of(event.clientY))

  def viewport(): Windows.Area =
    Windows.Area(width = Px.of(window.innerWidth.toDouble), height = Px.of(window.innerHeight.toDouble))

  def closes(event: KeyboardEvent): Boolean =
    event.key == "Escape" && !event.defaultPrevented && !(event.metaKey || event.ctrlKey || event.altKey) &&
      !typing(event.target)

  def typing(target: EventTarget): Boolean = target match
    case _: HTMLInputElement | _: HTMLTextAreaElement | _: HTMLSelectElement => true
    case element: HTMLElement                                                => element.isContentEditable
    case _                                                                   => false

  def place(element: HTMLElement, placed: Windows.Placed): Unit =
    element.writeProperty(s"--${Token.WinLeft.name}", placed.frame.left)
    element.writeProperty(s"--${Token.WinTop.name}", placed.frame.top)
    element.writeProperty(s"--${Token.WinWidth.name}", placed.frame.width)
    element.writeProperty(s"--${Token.WinHeight.name}", placed.frame.height)
    element.writeProperty(s"--${Token.WinLayer.name}", placed.rank)
