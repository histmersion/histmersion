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

final class QueryBar(
    filter: Signal[Filter],
    refine: (Filter => Filter) => Unit,
    held: Entitlements,
    transport: Fetcher,
    config: UiConfig
):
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
        div(Classes.of(Class.BtnGroup), words),
        div(Classes.of(Class.BtnGroup), held.allowed[Permission.LibraryRead].fold(emptyNode)(chipInput)),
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

  private def words: HtmlElement =
    input(
      typ := "search",
      Classes.of(Class.Field),
      placeholder := "Search the corpus",
      aria.label := "Search the corpus",
      inContext(element =>
        filter.map(_.words).distinct --> (shown =>
          if element.ref.value.trim.isEmpty || shown.isDefined then
            element.ref.value = shown.fold("")(text => Sidebar.written(text))
        )
      ),
      onInput.mapToValue.compose(_.settled(Delay.configured(config.debounce.searchMs))) --> (text =>
        refine(_.searching(Filter.words(text)))
      )
    )

  private def chipInput(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val suggestions = Request.of(SearchOperations, SearchOperations.Labels, transport)
    val shown: Signal[Vector[Facet]] =
      suggestions.state.combineWith(typed.signal).map { (loaded, text) =>
        if text.trim.isEmpty then Vector.empty
        else loaded.shown.fold(Vector.empty[Facet])(_.firstOf(Rows.configured(config.facetSuggestions)))
      }
    div(
      Classes.of(Class.ChipsHost),
      select(
        Classes.of(Class.Field),
        aria.label := "Filter by",
        Filter.Chip.Field.values.toVector.map(each => option(value := each.key, each.label)),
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
        aria.autoComplete := "list",
        controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer),
        typed.signal.changes
          .settled(Delay.configured(config.debounce.suggestMs))
          .withCurrentValueOf(field.signal, filter) --> { (text, chosen, current) =>
          highlighted.set(None)
          if text.trim.nonEmpty then
            suggestions.run(
              Facet.Asked(
                field = chosen.facet,
                prefix = Filter.present[Facet.Prefix](text),
                filter = current.asked(limit = None, offset = None)
              )
            )
        },
        shown --> offered.writer,
        onKeyDown --> (event => key(event, offered.now(), field.now()))
      ),
      ul(
        Classes.of(Class.Suggest),
        role := "listbox",
        Classes.when(shown.map(_.isEmpty), Class.IsHidden),
        children <-- shown.combineWith(highlighted.signal).map { (listed, active) =>
          listed.zipWithIndex.map((facet, index) => suggestion(facet, active.contains(index)))
        }
      )
    )

  private def key(event: KeyboardEvent, listed: Vector[Facet], chosen: Filter.Chip.Field): Unit = event.key match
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
    case _ => ()

  private def suggestion(facet: Facet, active: Boolean): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      Classes.when(Val(active), Class.IsCurrent),
      role := "option",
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

  private def chipItem(chip: Filter.Chip): HtmlElement =
    li(
      Classes.of(Class.Chip),
      span(s"${chip.field.label}: ${chip.text}"),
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
    div(
      Classes.of(Class.ChipsHost),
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
      ul(
        Classes.of(Class.Suggest),
        role := "menu",
        Classes.when(presetsShown.signal.map(!_), Class.IsHidden),
        children <-- periods.state.map(QueryBar.presetsOf).map(_.map(preset))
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
