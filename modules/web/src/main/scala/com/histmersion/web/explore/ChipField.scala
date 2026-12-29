package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.search.{Facet, SearchOperations}
import api.library.sources.Source
import api.settings.instance.UiConfig
import web.explore.Delay.settled
import web.explore.Rows.firstOf
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.widgets.StatusBadge

import com.raquo.laminar.api.L.*
import org.scalajs.dom.KeyboardEvent

import java.util.Locale

final class ChipField(
    transport: Fetcher,
    config: UiConfig,
    filter: Signal[Filter],
    refine: (Filter => Filter) => Unit,
    field: Filter.Chip.Field,
    caption: String,
    hint: String
)(using Allowed[Permission.LibraryRead]):
  private val typed: Var[String] = Var("")
  private val highlighted: Var[Option[Int]] = Var(None)
  private val offered: Var[Vector[Facet]] = Var(Vector.empty)
  private val suggestions: Request[Facet.Asked, Vector[Facet]] =
    Request.of(SearchOperations, SearchOperations.Labels, transport)
  private val remembered: Var[Suggestions] = Var(Suggestions.none)
  private val pending: Var[Option[(Suggestions.Scope, Facet.Prefix)]] = Var(None)

  private def scoped(current: Filter): Suggestions.Scope =
    Suggestions.Scope(field, current.without(field).asking.asked(limit = None, offset = None))

  def element: HtmlElement =
    val shown: Signal[Vector[Facet]] =
      typed.signal.combineWith(filter, remembered.signal).map { (text, current, known) =>
        Filter
          .present[Facet.Prefix](text)
          .fold(Vector.empty[Facet])(prefix =>
            known
              .offered(scoped(current), prefix)
              .filterNot(facet => field.suggested(facet.value).exists(current.chips.contains))
              .firstOf(Rows.configured(config.facetSuggestions))
          )
      }
    div(
      Classes.of(Class.F),
      label(forId := ChipField.inputId(field), caption),
      div(
        Classes.of(Class.ChipsHost),
        div(
          Classes.of(Class.Field, Class.Chips),
          children <-- filter.map(_.chipsOf(field)).split(identity)((chip, _, _) => chipItem(chip)),
          input(
            typ := "text",
            Classes.of(Class.ChipInput),
            idAttr := ChipField.inputId(field),
            placeholder := hint,
            role := "combobox",
            aria.autoComplete := "list",
            aria.controls := ChipField.listId(field),
            aria.expanded <-- shown.map(_.nonEmpty),
            aria.activeDescendant <-- highlighted.signal.map(_.fold("")(ChipField.optionId(field, _))),
            controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer),
            typed.signal.changes
              .settled(Delay.configured(config.debounce.suggestMs))
              .withCurrentValueOf(filter) --> { (text, current) =>
              highlighted.set(None)
              Filter.present[Facet.Prefix](text).foreach { prefix =>
                val scope = scoped(current)
                remembered.update(_.within(scope))
                if !remembered.now().known(scope, prefix) then
                  pending.set(Some((scope, prefix)))
                  suggestions.run(Facet.Asked(field = field.facet, prefix = Some(prefix), filter = scope.filter))
              }
            },
            suggestions.state --> {
              case Loaded.Ready(facets) =>
                pending.now().foreach((scope, prefix) => remembered.update(_.answered(scope, prefix, facets)))
              case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
            },
            shown --> offered.writer,
            onKeyDown.compose(_.withCurrentValueOf(filter)) --> ((event, current) => key(event, current)),
            onBlur --> (_ => highlighted.set(None))
          )
        ),
        ul(
          Classes.of(Class.Suggest),
          role := "listbox",
          idAttr := ChipField.listId(field),
          Classes.when(shown.map(_.isEmpty), Class.IsHidden),
          children <-- shown.combineWith(highlighted.signal).map { (listed, active) =>
            listed.zipWithIndex.map((facet, index) => suggestion(facet, index, active.contains(index)))
          }
        )
      )
    )

  private def key(event: KeyboardEvent, current: Filter): Unit =
    val listed = offered.now()
    event.key match
      case "ArrowDown" =>
        event.preventDefault()
        highlighted.update(ChipField.moved(_, listed.size, ChipField.Step.Forward))
      case "ArrowUp" =>
        event.preventDefault()
        highlighted.update(ChipField.moved(_, listed.size, ChipField.Step.Back))
      case "Enter" =>
        event.preventDefault()
        val picked = highlighted.now().flatMap(listed.lift).flatMap(facet => field.suggested(facet.value))
        picked.orElse(field.chip(typed.now())).foreach(add)
      case "Escape" =>
        typed.set("")
        highlighted.set(None)
      case "Backspace" if typed.now().isEmpty =>
        current.chipsOf(field).lastOption.foreach(chip => refine(_.removing(chip)))
      case _ => ()

  private def suggestion(facet: Facet, index: Int, active: Boolean): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      Classes.when(Val(active), Class.IsCurrent),
      role := "option",
      idAttr := ChipField.optionId(field, index),
      aria.selected := active,
      span(ChipField.shown(field, Sidebar.written(facet.value))),
      span(Classes.of(Class.Muted), Sidebar.written(facet.count)),
      onMouseDown.preventDefault --> (_ => field.suggested(facet.value).foreach(add))
    )

  private def add(chip: Filter.Chip): Unit =
    refine(_.adding(chip))
    typed.set("")
    highlighted.set(None)

  private def chipItem(chip: Filter.Chip): HtmlElement =
    span(
      Classes.of(Class.Chip),
      ChipField.mark(chip).fold(emptyNode)(StatusBadge.dot),
      span(ChipField.shown(field, chip.text)),
      button(
        typ := "button",
        Classes.of(Class.ChipX),
        aria.label := s"Remove ${caption.toLowerCase(Locale.ROOT)} ${chip.text}",
        "×",
        onClick --> (_ => refine(_.removing(chip)))
      )
    )

object ChipField:
  def inputId(field: Filter.Chip.Field): String = s"f-${field.key}"

  def listId(field: Filter.Chip.Field): String = s"f-${field.key}-suggestions"

  def optionId(field: Filter.Chip.Field, index: Int): String = s"${listId(field)}-$index"

  def mark(chip: Filter.Chip): Option[Source.Status] = chip match
    case Filter.Chip.Status(status) => StatusBadge.read(Sidebar.written(status))
    case Filter.Chip.Tag(_) | Filter.Chip.Author(_) | Filter.Chip.Place(_) | Filter.Chip.Gazetteer(_) |
        Filter.Chip.Topic(_) | Filter.Chip.Goal(_) =>
      None

  def shown(field: Filter.Chip.Field, text: String): String = field match
    case Filter.Chip.Field.Statuses => StatusBadge.read(text).fold(text)(StatusBadge.label)
    case Filter.Chip.Field.Tags | Filter.Chip.Field.Authors | Filter.Chip.Field.Places | Filter.Chip.Field.Gazetteers |
        Filter.Chip.Field.Topics | Filter.Chip.Field.Goals =>
      text

  enum Step derives CanEqual:
    case Forward
    case Back

  def moved(current: Option[Int], size: Int, step: Step): Option[Int] =
    if size <= 0 then None
    else
      step match
        case Step.Forward => Some(current.fold(0)(at => (at + 1) % size))
        case Step.Back    => Some(current.fold(size - 1)(at => (at - 1 + size) % size))
