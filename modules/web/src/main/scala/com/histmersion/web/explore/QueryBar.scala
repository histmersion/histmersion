package com.histmersion
package web.explore

import api.catalogue.periods.{HistoricalPeriod, PeriodsOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.search.{Facet, SearchOperations}
import api.settings.instance.UiConfig
import web.explore.Delay.settled
import web.explore.Rows.firstOf
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.KeyboardEvent

import java.util.Locale

final class QueryBar(held: Entitlements, transport: Fetcher, config: UiConfig, draft: SearchDraft^):
  private val filter: Signal[Filter] = draft.filter

  private def refine(change: Filter => Filter): Unit = draft.refine(change)

  private val field: Var[Filter.Chip.Field] = Var(Filter.Chip.Field.Tags)
  private val typed: Var[String] = Var("")
  private val highlighted: Var[Option[Int]] = Var(None)
  private val presetsShown: Var[Boolean] = Var(false)
  private val offered: Var[Vector[Facet]] = Var(Vector.empty)

  def element: HtmlElement =
    div(
      Classes.of(Class.ExploreFilter),
      div(
        Classes.of(Class.Toolbar),
        div(Classes.of(Class.BtnGroup), draft.field()),
        div(Classes.of(Class.BtnGroup), held.allowed[Permission.LibraryRead].fold(emptyNode)(chipInput)),
        div(
          Classes.of(Class.BtnGroup),
          held.allowed[Permission.CatalogueRead].fold(emptyNode) { allowed =>
            given Allowed[Permission.CatalogueRead] = allowed
            PlacePicker(transport, config, filter, chip => refine(_.adding(chip))).element
          }
        ),
        div(
          Classes.of(Class.BtnGroup),
          held.allowed[Permission.CatalogueRead].fold(emptyNode)(presets),
          inView,
          button(typ := "button", Classes.of(Class.Btn), "Clear", onClick --> (_ => refine(_.cleared)))
        )
      ),
      ul(
        Classes.of(Class.FilterChips),
        aria.label := "Active filters",
        children <-- filter.map(_.chips).split(identity)((chip, _, _) => chipItem(chip))
      )
    )

  private def chipInput(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val suggestions = Request.of(SearchOperations, SearchOperations.Labels, transport)
    val remembered: Var[Suggestions] = Var(Suggestions.none)
    val pending: Var[Option[(Suggestions.Scope, Facet.Prefix)]] = Var(None)
    def scoped(chosen: Filter.Chip.Field, current: Filter): Suggestions.Scope =
      Suggestions.Scope(chosen, current.asking.asked(limit = None, offset = None))
    val shown: Signal[Vector[Facet]] =
      typed.signal.combineWith(field.signal, filter, remembered.signal).map { (text, chosen, current, known) =>
        Filter
          .present[Facet.Prefix](text)
          .fold(Vector.empty[Facet])(prefix =>
            known.offered(scoped(chosen, current), prefix).firstOf(Rows.configured(config.facetSuggestions))
          )
      }
    div(
      Classes.of(Class.ChipsHost),
      select(
        Classes.of(Class.Field),
        aria.label := "Filter by",
        Filter.Chip.Field.facetted.map(each => option(value := each.key, each.label)),
        controlled(
          value <-- field.signal.map(_.key),
          onChange.mapToValue --> (key => Filter.Chip.Field.keyed(key).foreach(field.set))
        )
      ),
      input(
        typ := "text",
        Classes.of(Class.Field),
        placeholder := "Add a filter",
        aria.label := "Add a filter",
        role := "combobox",
        aria.autoComplete := "list",
        aria.controls := QueryBar.listId,
        aria.expanded <-- shown.map(_.nonEmpty),
        aria.activeDescendant <-- highlighted.signal.map(_.fold("")(QueryBar.optionId)),
        controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer),
        typed.signal.changes
          .settled(Delay.configured(config.debounce.suggestMs))
          .withCurrentValueOf(field.signal, filter) --> { (text, chosen, current) =>
          highlighted.set(None)
          Filter.present[Facet.Prefix](text).foreach { prefix =>
            val scope = scoped(chosen, current)
            remembered.update(_.within(scope))
            if !remembered.now().known(scope, prefix) then
              pending.set(Some((scope, prefix)))
              suggestions.run(Facet.Asked(field = chosen.facet, prefix = Some(prefix), filter = scope.filter))
          }
        },
        suggestions.state --> {
          case Loaded.Ready(facets) =>
            pending.now().foreach((scope, prefix) => remembered.update(_.answered(scope, prefix, facets)))
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        },
        shown --> offered.writer,
        onKeyDown.compose(_.withCurrentValueOf(filter)) --> ((event, current) =>
          key(event, offered.now(), field.now(), current)
        )
      ),
      ul(
        Classes.of(Class.Suggest),
        role := "listbox",
        idAttr := QueryBar.listId,
        Classes.when(shown.map(_.isEmpty), Class.IsHidden),
        children <-- shown.combineWith(highlighted.signal).map { (listed, active) =>
          listed.zipWithIndex.map((facet, index) => suggestion(facet, index, active.contains(index)))
        }
      )
    )

  private def key(event: KeyboardEvent, listed: Vector[Facet], chosen: Filter.Chip.Field, current: Filter): Unit =
    event.key match
      case "ArrowDown" =>
        event.preventDefault()
        highlighted.update(QueryBar.moved(_, listed.size, QueryBar.Step.Forward))
      case "ArrowUp" =>
        event.preventDefault()
        highlighted.update(QueryBar.moved(_, listed.size, QueryBar.Step.Back))
      case "Enter" =>
        event.preventDefault()
        val picked = highlighted.now().flatMap(listed.lift).flatMap(facet => chosen.suggested(facet.value))
        picked.orElse(chosen.chip(typed.now())).foreach(add)
      case "Escape" =>
        typed.set("")
        highlighted.set(None)
      case "Backspace" if typed.now().isEmpty =>
        current.chips.lastOption.foreach(chip => refine(_.removing(chip)))
      case _ => ()

  private def suggestion(facet: Facet, index: Int, active: Boolean): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      Classes.when(Val(active), Class.IsCurrent),
      role := "option",
      idAttr := QueryBar.optionId(index),
      aria.selected := active,
      span(Sidebar.written(facet.value)),
      span(Classes.of(Class.Muted), Sidebar.written(facet.count)),
      onMouseDown.preventDefault.compose(_.sample(field.signal)) --> (chosen =>
        chosen.suggested(facet.value).foreach(add)
      )
    )

  private def add(chip: Filter.Chip): Unit =
    refine(_.adding(chip))
    typed.set("")
    highlighted.set(None)

  private def chipLabel(chip: Filter.Chip): HtmlElement =
    val plain = span(s"${chip.field.label}: ${chip.text}")
    chip match
      case Filter.Chip.Gazetteer(id) =>
        held
          .allowed[Permission.CatalogueRead]
          .fold(plain)(allowed => span(s"${chip.field.label}: ", PlacePicker.label(id, transport)(using allowed)))
      case Filter.Chip.Tag(_) | Filter.Chip.Author(_) | Filter.Chip.Place(_) | Filter.Chip.Topic(_) |
          Filter.Chip.Status(_) =>
        plain

  private def chipItem(chip: Filter.Chip): HtmlElement =
    li(
      Classes.of(Class.Chip),
      chipLabel(chip),
      button(
        typ := "button",
        Classes.of(Class.ChipX),
        aria.label := s"Remove ${chip.field.label.toLowerCase(Locale.ROOT)} ${chip.text}",
        "×",
        onClick --> (_ => refine(_.removing(chip)))
      )
    )

  private def presets(allowed: Allowed[Permission.CatalogueRead]): HtmlElement =
    given Allowed[Permission.CatalogueRead] = allowed
    val periods = Request.of(PeriodsOperations, PeriodsOperations.Search, transport)
    val mine = held.allowed[Permission.PersonalRead].map { reading =>
      MyPeriods(
        held,
        transport,
        filter,
        chosen =>
          presetsShown.set(false)
          refine(_.during(start = Some(chosen.from), end = Some(chosen.to)))
      )(using reading)
    }
    val presetRows = periods.state.map(QueryBar.presetsOf).map(_.map(preset))
    div(
      Classes.of(Class.ChipsHost),
      mine.fold(emptyMod)(_.binders),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnToggle),
        Classes.when(presetsShown.signal, Class.IsCurrent),
        aria.expanded <-- presetsShown.signal,
        "Periods",
        onClick --> { _ =>
          presetsShown.update(!_)
          periods.run((None, None, None, None))
        }
      ),
      onKeyDown.filter(_.key == "Escape") --> (_ => presetsShown.set(false)),
      ul(
        Classes.of(Class.Suggest),
        role := "menu",
        Classes.when(presetsShown.signal.map(!_), Class.IsHidden),
        children <-- mine.fold(presetRows)(own => own.items.combineWith(presetRows).map(_ ++ _))
      )
    )

  private def preset(period: HistoricalPeriod): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      role := "menuitem",
      span(Sidebar.written(period.label)),
      span(Classes.of(Class.Muted), Year.span(start = Some(period.period.start), end = Some(period.period.end))),
      onClick --> { _ =>
        presetsShown.set(false)
        refine(_.during(start = Some(period.period.start), end = Some(period.period.end)))
      }
    )

  private def inView: HtmlElement =
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnToggle),
      Classes.when(filter.map(_.scope == Filter.Scope.InView), Class.IsCurrent),
      aria.pressed <-- filter.map(shown => (shown.scope == Filter.Scope.InView).toString),
      disabled <-- filter.map(_.box.isEmpty),
      title := "Only what the map shows",
      "In view",
      onClick --> (_ =>
        refine(current =>
          current.scoped(
            if current.scope == Filter.Scope.InView then Filter.Scope.Anywhere else Filter.Scope.InView
          )
        )
      )
    )

object QueryBar:
  def listId: String = "filter-suggestions"

  def optionId(index: Int): String = s"$listId-$index"

  enum Step derives CanEqual:
    case Forward
    case Back

  def moved(current: Option[Int], size: Int, step: Step): Option[Int] =
    if size <= 0 then None
    else
      step match
        case Step.Forward => Some(current.fold(0)(at => (at + 1) % size))
        case Step.Back    => Some(current.fold(size - 1)(at => (at - 1 + size) % size))

  def presetsOf(loaded: Loaded[Vector[HistoricalPeriod]]): Vector[HistoricalPeriod] =
    loaded.shown.fold(Vector.empty[HistoricalPeriod])(_.filter(_.preset.isDefined))
