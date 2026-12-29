package com.histmersion
package web.widgets

import api.kernel.style.{Class, Token}
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.markup.Classes
import web.windows.Px

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import org.scalajs.dom.{document, window, Element, EventTarget, HTMLElement, KeyboardEvent, MouseEvent}

final class ContextMenu[K, A](actions: ContextMenu.Actions[K, A]^):
  private def entries(thing: K): Vector[ContextMenu.Entry[A]] = actions.entries(thing)
  private def run(chosen: A): Unit = actions.run(chosen)

  private val open: Var[Option[ContextMenu.Open[A]]] = Var(None)

  def element: HtmlElement = div(Classes.of(Class.ContextMenuRoot), child.maybe <-- open.signal.map(_.map(menu)))

  def show(opened: ContextMenu.Open[A]): Unit = open.set(Some(opened))

  def close(focusBack: ContextMenu.FocusBack): Unit =
    val was = open.now()
    open.set(None)
    focusBack match
      case ContextMenu.FocusBack.Back => was.flatMap(_.back).filter(_.isConnected).foreach(_.focus())
      case ContextMenu.FocusBack.Stay => ()

  def on(title: String, thing: K): Modifier[HtmlElement] = Seq(
    onContextMenu --> { event =>
      val listed = if ContextMenu.native(event) then Vector.empty else entries(thing)
      if listed.nonEmpty then
        event.preventDefault()
        event.stopPropagation()
        show(
          ContextMenu.Open(
            title = title,
            entries = listed,
            x = Px.of(event.clientX),
            y = Px.of(event.clientY),
            back = ContextMenu.element(event.currentTarget)
          )
        )
    },
    onKeyDown --> { event =>
      if ContextMenu.menuKey(event) then
        val listed = entries(thing)
        if listed.nonEmpty then
          event.preventDefault()
          event.stopPropagation()
          Option(document.activeElement)
            .flatMap(ContextMenu.element)
            .orElse(ContextMenu.element(event.currentTarget))
            .foreach(under(_, title, listed))
    }
  )

  def button(title: String, thing: K): HtmlElement =
    L.button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnIcon, Class.BtnSm, Class.MenuBtn),
      aria.label := title,
      L.title := title,
      aria.hasPopup := true,
      aria.expanded <-- open.signal.map(_.exists(_.title == title)),
      Icon.More.element,
      onClick --> { event =>
        event.stopPropagation()
        if open.now().exists(_.title == title) then close(ContextMenu.FocusBack.Stay)
        else ContextMenu.element(event.currentTarget).foreach(under(_, title, entries(thing)))
      }
    )

  private def under(anchor: HTMLElement, title: String, entries: Vector[ContextMenu.Entry[A]]): Unit =
    val box = anchor.getBoundingClientRect()
    show(
      ContextMenu.Open(
        title = title,
        entries = entries,
        x = Px.of(box.left),
        y = Px.of(box.bottom + 2),
        back = Some(anchor)
      )
    )

  private def menu(opened: ContextMenu.Open[A]): HtmlElement =
    div(
      Classes.of(Class.ContextMenu),
      role := "menu",
      aria.label := opened.title,
      tabIndex := -1,
      onMountCallback { mounted =>
        val node = mounted.thisNode.ref
        val box = node.getBoundingClientRect()
        val (x, y) = ContextMenu.place(
          ContextMenu.Spot(opened.x, opened.y),
          ContextMenu.Size(Px.of(box.width), Px.of(box.height)),
          ContextMenu.Size(Px.of(window.innerWidth), Px.of(window.innerHeight))
        )
        node.writeProperty(s"--${Token.MenuX.name}", x)
        node.writeProperty(s"--${Token.MenuY.name}", y)
        ContextMenu.items(node).headOption.fold(node.focus())(_.focus())
      },
      documentEvents(_.onPointerDown) --> { event =>
        event.target match
          case target: Element if Option(target.closest(".context-menu, .menu-btn")).isEmpty =>
            close(ContextMenu.FocusBack.Stay)
          case _ => ()
      },
      onKeyDown --> { event =>
        val all = event.currentTarget match
          case node: Element => ContextMenu.items(node)
          case _             => Vector.empty
        val at = all.indexWhere(_ eq document.activeElement)
        def go(index: Int): Unit =
          if all.nonEmpty then
            event.preventDefault()
            all((index + all.size) % all.size).focus()
        event.key match
          case "ArrowDown" => go(at + 1)
          case "ArrowUp"   => go(if at < 0 then all.size - 1 else at - 1)
          case "Home"      => go(0)
          case "End"       => go(all.size - 1)
          case "Escape"    =>
            event.preventDefault()
            event.stopPropagation()
            close(ContextMenu.FocusBack.Back)
          case "Tab" => close(ContextMenu.FocusBack.Stay)
          case _     => ()
      },
      p(Classes.of(Class.ContextMenuTitle), opened.title),
      opened.entries.map {
        case ContextMenu.Entry.Separator => div(Classes.of(Class.ContextMenuSep), role := "separator")
        case ContextMenu.Entry.Action(label, act, hint, pressed, enabled) =>
          L.button(
            typ := "button",
            Classes.of(Class.ContextMenuItem),
            role := (if pressed.isDefined then "menuitemcheckbox" else "menuitem"),
            pressed.map(on => aria.checked := (if on then "true" else "false")),
            disabled := !enabled,
            hint.map(text => L.title := text),
            span(Classes.of(Class.ContextMenuLabel), label),
            hint.filter(_ => !enabled).map(text => span(Classes.of(Class.ContextMenuHint), text)),
            onClick --> { _ =>
              close(ContextMenu.FocusBack.Back)
              run(act)
            }
          )
      }
    )

object ContextMenu:
  trait Actions[K, A]:
    def entries(thing: K): Vector[Entry[A]]
    def run(chosen: A): Unit

  enum Entry[+A] derives CanEqual:
    case Action(label: String, act: A, hint: Option[String], pressed: Option[Boolean], enabled: Boolean)
    case Separator

  object Entry:
    def action[A](label: String, act: A): Entry[A] =
      Entry.Action(label, act, hint = None, pressed = None, enabled = true)

  enum FocusBack derives CanEqual:
    case Back, Stay

  final case class Open[A](title: String, entries: Vector[Entry[A]], x: Px, y: Px, back: Option[HTMLElement])
  final case class Spot(x: Px, y: Px)
  final case class Size(width: Px, height: Px)

  def margin: Px = Px.of(8)

  def menuKey(event: KeyboardEvent): Boolean = event.key == "ContextMenu" || (event.shiftKey && event.key == "F10")

  def place(at: Spot, menu: Size, viewport: Size): (Px, Px) =
    def along(start: Px, extent: Px, room: Px): Px =
      val flipped = if room <= (start + extent + margin) then (start - extent).atLeast(margin) else start
      flipped.atMost(room - extent - margin).atLeast(margin)
    (
      along(start = at.x, extent = menu.width, room = viewport.width),
      along(start = at.y, extent = menu.height, room = viewport.height)
    )

  private def nativeHere: String =
    "input, textarea, select, [contenteditable], .note-text a, .reading-links a, .reading-findings a, .detail-card a"

  private def native(event: MouseEvent): Boolean =
    val selected = Option(window.getSelection()).exists(_.toString.trim.nonEmpty)
    selected || (event.target match
      case target: Element => Option(target.closest(nativeHere)).isDefined
      case _               => false)

  private def element(target: EventTarget): Option[HTMLElement] = target match
    case found: HTMLElement => Some(found)
    case _                  => None

  private def items(menu: Element): Vector[HTMLElement] =
    val found = menu.querySelectorAll("[role=menuitem]:not([disabled]), [role=menuitemcheckbox]:not([disabled])")
    Vector.tabulate(found.length)(found(_)).collect { case item: HTMLElement => item }
