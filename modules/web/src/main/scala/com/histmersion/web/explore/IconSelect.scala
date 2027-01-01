package com.histmersion
package web.explore

import api.kernel.style.{Class, Token}
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.results.Sidebar
import web.kernel.markup.Classes
import web.widgets.Icon
import web.windows.Px

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{EventTarget, HTMLElement, KeyboardEvent, Node as DomNode}

final class IconSelect(
    name: String,
    choices: Signal[Vector[LayerChoice]],
    chosen: Signal[Option[PointLayers.Word]],
    choose: Option[PointLayers.Word] => Unit
):
  private val open: Var[Boolean] = Var(false)
  private val active: Var[Int] = Var(0)
  private val held: Var[Vector[LayerChoice]] = Var(Vector.empty)
  private val picked: Var[Option[PointLayers.Word]] = Var(None)

  def element: HtmlElement =
    val shown = choices.combineWith(chosen).map((all, word) => LayerChoice.chosen(all, word))
    div(
      Classes.of(Class.IconSelect),
      choices --> held.writer,
      chosen --> picked.writer,
      inContext { box =>
        def list: Option[HTMLElement] = IconSelect.child(box.ref, Class.IconSelectList)
        def trigger: Option[HTMLElement] = IconSelect.child(box.ref, Class.Btn)
        def unfold(): Unit =
          active.set(held.now().indexWhere(_.word == picked.now()).max(0))
          open.set(true)
          for
            button <- trigger
            shownList <- list
          do
            val frame = button.getBoundingClientRect()
            shownList.writeProperty(s"--${Token.PopX.name}", Px.of(frame.left))
            shownList.writeProperty(s"--${Token.PopY.name}", Px.of(frame.bottom))
            shownList.writeProperty(s"--${Token.PopMinw.name}", Px.of(frame.width))
            shownList.focus()
        def fold(refocus: Boolean): Unit =
          if open.now() then
            open.set(false)
            if refocus then trigger.foreach(_.focus())
        def pick(index: Int): Unit =
          held.now().lift(index).foreach(choice => choose(choice.word))
          fold(refocus = true)
        def keyed(event: KeyboardEvent): Unit =
          Sidebar.stepped(Some(active.now()), held.now().size, event.key) match
            case Some(next) =>
              event.preventDefault()
              active.set(next)
            case None =>
              event.key match
                case "Enter" | " " =>
                  event.preventDefault()
                  pick(active.now())
                case "Escape" =>
                  event.preventDefault()
                  event.stopPropagation()
                  fold(refocus = true)
                case "Tab" => fold(refocus = false)
                case _     => ()
        Seq(
          button(
            typ := "button",
            Classes.of(Class.Btn),
            aria.label := name,
            title := name,
            aria.hasPopup := true,
            aria.expanded <-- open.signal,
            child <-- shown.map(
              _.fold(emptyNode)(choice => span(Classes.of(Class.IconSelectIcon), IconSelect.icon(choice.icon)))
            ),
            span(
              Classes.of(Class.IconSelectLabel),
              child.text <-- shown.map(choice => s"$name: ${choice.fold("")(_.label)}")
            ),
            span(Classes.of(Class.IconSelectCaret), aria.hidden := true, "▾"),
            onClick --> (_ => if open.now() then fold(refocus = true) else unfold()),
            onKeyDown.filter(event => event.key == "ArrowDown" || event.key == "ArrowUp").preventDefault --> (_ =>
              unfold()
            )
          ),
          ul(
            Classes.of(Class.IconSelectList),
            Classes.when(open.signal.map(!_), Class.IsHidden),
            role := "listbox",
            tabIndex := -1,
            aria.label := name,
            onKeyDown --> keyed,
            children <-- choices.combineWith(chosen).map { (all, word) =>
              all.zipWithIndex.flatMap { (choice, index) =>
                val heading = choice.group
                  .filter(_ => index == 0 || all(index - 1).group != choice.group)
                  .map(group => li(Classes.of(Class.IconSelectGroup), role := "presentation", group))
                heading.toVector :+ li(
                  Classes.of(Class.IconSelectOption),
                  Classes.when(active.signal.map(_ == index), Class.IsActive),
                  role := "option",
                  aria.selected := choice.word == word,
                  choice.hint.fold(emptyMod)(hint => title := hint),
                  span(Classes.of(Class.IconSelectIcon), IconSelect.icon(choice.icon)),
                  span(choice.label),
                  onMouseMove --> (_ => if active.now() != index then active.set(index)),
                  onClick --> (_ => pick(index))
                )
              }
            }
          ),
          documentEvents(_.onPointerDown.useCapture)
            .filter(event => open.now() && !IconSelect.inside(box.ref, event.target)) --> (_ => fold(refocus = false))
        )
      }
    )

object IconSelect:
  def icon(shown: LayerChoice.Icon): Node = shown match
    case LayerChoice.Icon.Layer(kind)                => PointPanel.layerIcon(kind).element
    case LayerChoice.Icon.Tiers                      => Icon.TierPair.element
    case LayerChoice.Icon.Marker(shape, glyph, tier) => MapKey.badge(shape, glyph, tier.flatMap(looks).toSeq)
    case LayerChoice.Icon.Plain                      => emptyNode

  def looks(tier: PointLayers.Tier): Option[Class] = tier match
    case PointLayers.Tier.Attested  => None
    case PointLayers.Tier.Catalogue => Some(Class.IsCatalogue)

  def inside(box: HTMLElement, target: EventTarget): Boolean = target match
    case node: DomNode => box.contains(node)
    case _             => false

  def child(box: HTMLElement, look: Class): Option[HTMLElement] =
    Option(box.querySelector(s".${look.name}")).collect { case found: HTMLElement => found }
