package com.histmersion
package web.widgets

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.search.{Facet, Search, SearchOperations}
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.Delay
import web.explore.Delay.settled
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.KeyboardEvent

final class ChipInput(
    transport: Fetcher,
    look: ChipInput.Look,
    delay: Delay,
    values: Signal[Vector[ChipInput.Entry]],
    changed: Vector[ChipInput.Entry] => Unit
)(using Allowed[Permission.LibraryRead]):
  private val typed: Var[String] = Var("")
  private val highlighted: Var[Option[Int]] = Var(None)
  private val answered: Var[Vector[Facet]] = Var(Vector.empty)
  private val focused: Var[Boolean] = Var(false)
  private val listedNow: Var[Vector[ChipInput.Entry]] = Var(Vector.empty)
  private val heldNow: Var[Vector[ChipInput.Entry]] = Var(Vector.empty)
  private val suggestions: Request[Facet.Asked, Vector[Facet]] =
    Request.of(SearchOperations, SearchOperations.Labels, transport)

  def element: HtmlElement =
    val offered: Signal[Vector[ChipInput.Entry]] =
      answered.signal
        .combineWith(values, typed.signal, focused.signal)
        .map((facets, held, text, inside) =>
          if inside && text.trim.nonEmpty then ChipInput.offered(facets, held) else Vector.empty
        )
    div(
      Classes.of(Class.ChipsHost),
      div(
        Classes.of(Class.Field, Class.Chips),
        children <-- values.map(_.zipWithIndex).split(_._1)((entry, _, _) => chip(entry)),
        input(
          typ := "text",
          Classes.of(Class.ChipInput),
          autoComplete := "off",
          spellCheck := false,
          placeholder := look.placeholder,
          aria.label := look.caption,
          role := "combobox",
          aria.autoComplete := "list",
          aria.controls := look.listId,
          aria.expanded <-- offered.map(_.nonEmpty),
          aria.activeDescendant <-- highlighted.signal.map(_.fold("")(look.optionId)),
          controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer),
          typed.signal.changes.settled(delay) --> { text =>
            highlighted.set(None)
            ChipInput
              .prefix(text)
              .fold(answered.set(Vector.empty))(prefix =>
                suggestions.run(Facet.Asked(field = look.field, prefix = Some(prefix), filter = look.scope))
              )
          },
          suggestions.state --> {
            case Loaded.Ready(facets) => answered.set(facets)
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          onFocus --> (_ => focused.set(true)),
          onBlur --> { _ =>
            focused.set(false)
            highlighted.set(None)
          },
          offered --> listedNow.writer,
          values --> heldNow.writer,
          onKeyDown --> (event => key(event))
        )
      ),
      ul(
        Classes.of(Class.Suggest),
        role := "listbox",
        idAttr := look.listId,
        Classes.when(offered.map(_.isEmpty), Class.IsHidden),
        children <-- offered.combineWith(highlighted.signal).map { (listed, active) =>
          listed.zipWithIndex.map((entry, index) => option(entry, index, active.contains(index)))
        }
      )
    )

  private def key(event: KeyboardEvent): Unit =
    val listed = listedNow.now()
    val held = heldNow.now()
    event.key match
      case "ArrowDown" if listed.nonEmpty =>
        event.preventDefault()
        highlighted.update(ChipInput.moved(_, listed.size, forward = true))
      case "ArrowUp" if listed.nonEmpty =>
        event.preventDefault()
        highlighted.update(ChipInput.moved(_, listed.size, forward = false))
      case "Enter" =>
        event.preventDefault()
        highlighted.now().flatMap(listed.lift).orElse(ChipInput.Entry.typed(typed.now())).foreach(add)
      case "Escape" if listed.nonEmpty =>
        event.preventDefault()
        event.stopPropagation()
        answered.set(Vector.empty)
        highlighted.set(None)
      case "Backspace" if typed.now().isEmpty && held.nonEmpty =>
        event.preventDefault()
        changed(held.dropRight(1))
      case _ => ()

  private def option(entry: ChipInput.Entry, index: Int, active: Boolean): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      Classes.when(Val(active), Class.IsCurrent),
      role := "option",
      idAttr := look.optionId(index),
      aria.selected := active,
      span(ChipInput.written(entry)),
      answered
        .now()
        .find(facet => ChipInput.Entry.of(facet) == entry)
        .fold(emptyNode)(facet => span(Classes.of(Class.Muted), ChipInput.counted(facet))),
      onMouseDown.preventDefault --> (_ => add(entry))
    )

  private def add(entry: ChipInput.Entry): Unit =
    changed(ChipInput.added(heldNow.now(), entry))
    typed.set("")
    answered.set(Vector.empty)
    highlighted.set(None)

  private def chip(entry: ChipInput.Entry): HtmlElement =
    span(
      Classes.of(Class.Chip),
      span(ChipInput.written(entry)),
      button(
        typ := "button",
        Classes.of(Class.ChipX),
        aria.label := s"Remove ${ChipInput.written(entry)}",
        "×",
        onClick --> (_ => changed(heldNow.now().filterNot(_ == entry)))
      )
    )

object ChipInput:
  type Entry = Entry.T
  object Entry extends Newtype[String, Pure]:
    def typed(text: String): Option[Entry] = Option(text.trim).filter(_.nonEmpty).map(carry)
    def of(facet: Facet): Entry = carry(summon[DomValue[Facet.Value]].write(facet.value))

  final case class Look(field: Facet.Field, caption: String, placeholder: String, scope: Search.Asked):
    def listId: String = s"chips-${written(field)}-suggestions"
    def optionId(index: Int): String = s"$listId-$index"

  def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def counted(facet: Facet): String = written(facet.count)

  def prefix(text: String): Option[Facet.Prefix] =
    Option(text.trim).filter(_.nonEmpty).flatMap(trimmed => summon[DomValue[Facet.Prefix]].read(trimmed).toOption)

  def offered(facets: Vector[Facet], held: Vector[Entry]): Vector[Entry] =
    facets.map(Entry.of).distinct.filterNot(held.contains)

  def added(held: Vector[Entry], entry: Entry): Vector[Entry] = if held.contains(entry) then held else held :+ entry

  def moved(current: Option[Int], size: Int, forward: Boolean): Option[Int] =
    if size <= 0 then None
    else if forward then Some(current.fold(0)(at => (at + 1) % size))
    else Some(current.fold(size - 1)(at => (at - 1 + size) % size))
