package com.histmersion
package web.explore

import api.catalogue.places.Place
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.sources.Source
import api.settings.instance.UiConfig
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.Fetcher
import web.widgets.{Icon, StatusBadge}

import com.raquo.laminar.api.L.*

final class FiltersPanel(
    held: Entitlements,
    transport: Fetcher,
    config: UiConfig,
    draft: SearchDraft^,
    folded: Var[Boolean]
):
  private val filter: Signal[Filter] = draft.filter
  private val moreOpen: Var[Boolean] = Var(false)

  private def refine(change: Filter => Filter): Unit = draft.refine(change)

  def element(top: Modifier[HtmlElement], foot: Modifier[HtmlElement]): HtmlElement =
    val active = filter.map(_.active(config.time))
    div(
      Classes.of(Class.Fbar),
      Classes.when(folded.signal, Class.IsFolded),
      role := "search",
      aria.label := "Filters",
      filter.map(FiltersPanel.moreSet).distinct --> (set => if set then moreOpen.set(true)),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBare, Class.FilterRail),
        aria.expanded := false,
        aria.label <-- active.map(shown => s"Show the filters (${shown.size} active)"),
        title := "Show the filters",
        Icon.Filter.element,
        child.maybe <-- active.map(shown =>
          Option.when(shown.nonEmpty)(span(Classes.of(Class.RailCount), shown.size.toString))
        ),
        onClick --> (_ => folded.set(false))
      ),
      div(
        Classes.of(Class.FilterBody),
        top,
        div(
          Classes.of(Class.FilterHead),
          h2(Classes.of(Class.FilterTitle), "Filters"),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon),
            aria.expanded := true,
            aria.label := "Fold the filters",
            title := "Fold the filters to the side",
            Icon.FoldLeft.element,
            onClick --> (_ => folded.set(true))
          )
        ),
        div(
          Classes.of(Class.F),
          label(forId := FiltersPanel.wordsId, "Words"),
          input(
            typ := "search",
            Classes.of(Class.Field),
            idAttr := FiltersPanel.wordsId,
            placeholder := "words in the sources",
            draft.typing
          )
        ),
        held.allowed[Permission.CatalogueRead].fold(emptyNode) { allowed =>
          div(
            Classes.of(Class.F),
            label(forId := PlacePicker.inputId, "Place"),
            PlacePicker(
              transport,
              config,
              filter,
              refine,
              hint = "e.g. Anatolia"
            )(using allowed).element
          )
        },
        period,
        held.allowed[Permission.LibraryRead].fold(emptyNode) { allowed =>
          chips(Filter.Chip.Field.Topics, caption = "Topic", hint = "e.g. bronze age collapse")(using allowed)
        },
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost, Class.BtnBlock, Class.FiltersMoreToggle),
          aria.expanded <-- moreOpen.signal,
          aria.controls := FiltersPanel.moreId,
          child.text <-- moreOpen.signal.map(open => if open then "Fewer filters ▴" else "More filters ▾"),
          onClick --> (_ => moreOpen.update(!_))
        ),
        div(
          Classes.of(Class.FrowMore),
          idAttr := FiltersPanel.moreId,
          Classes.when(moreOpen.signal.map(!_), Class.IsHidden),
          held.allowed[Permission.LibraryRead].fold(emptyNode) { allowed =>
            given Allowed[Permission.LibraryRead] = allowed
            div(
              Classes.of(Class.FrowMore),
              chips(Filter.Chip.Field.Authors, caption = "Authors", hint = "e.g. Reich"),
              chips(Filter.Chip.Field.Statuses, caption = "Status", hint = "e.g. foundational"),
              chips(Filter.Chip.Field.Tags, caption = "Tags", hint = "e.g. sea peoples")
            )
          },
          published
        ),
        div(
          Classes.of(Class.FilterActive),
          div(
            Classes.of(Class.FilterActiveHead),
            span(
              Classes.of(Class.FilterActiveTitle),
              child.text <-- active.map(shown =>
                if shown.isEmpty then "No active filters" else s"Active filters · ${shown.size}"
              )
            ),
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
              disabled <-- active.map(_.isEmpty),
              "Clear all",
              onClick --> (_ => refine(_.clearedAll))
            )
          ),
          ul(
            Classes.of(Class.FilterChips),
            aria.label := "Active filters",
            children <-- active.split(identity)((shown, _, _) => li(activeChip(shown)))
          )
        ),
        foot
      )
    )

  private def chips(field: Filter.Chip.Field, caption: String, hint: String)(using
      Allowed[Permission.LibraryRead]
  ): HtmlElement =
    ChipField(transport, config, filter, refine, field, caption = caption, hint = hint).element

  private def period: HtmlElement =
    def latest(current: Filter): Year = current.to.getOrElse(config.time.defaultTo)
    def earliest(current: Filter): Year = current.from.getOrElse(config.time.defaultFrom)
    div(
      Classes.of(Class.F),
      label(forId := FiltersPanel.periodFromId, "Period"),
      div(
        Classes.of(Class.FPeriodEnds),
        yearEnd(
          id = FiltersPanel.periodFromId,
          caption = "Period from",
          shown = filter.map(earliest),
          changed = (current, year) =>
            Option.when(summon[Ordering[Year]].lteq(year, latest(current)))(
              current.during(start = Some(year), end = Some(latest(current)))
            )
        ),
        span(Classes.of(Class.Muted), "to"),
        yearEnd(
          id = FiltersPanel.periodToId,
          caption = "Period to",
          shown = filter.map(latest),
          changed = (current, year) =>
            Option.when(summon[Ordering[Year]].gteq(year, earliest(current)))(
              current.during(start = Some(earliest(current)), end = Some(year))
            )
        )
      ),
      span(Classes.of(Class.FHint, Class.Muted), "Also set by dragging on the timeline")
    )

  private def yearEnd(
      id: String,
      caption: String,
      shown: Signal[Year],
      changed: (Filter, Year) => Option[Filter]
  ): HtmlElement =
    val bad: Var[Boolean] = Var(false)
    input(
      typ := "text",
      Classes.of(Class.Field),
      idAttr := id,
      aria.label := caption,
      inputMode := "numeric",
      aria.invalid <-- bad.signal.map(_.toString),
      value <-- shown.map(_.reckoned),
      onChange.mapToValue.compose(_.withCurrentValueOf(filter)) --> { (text, current) =>
        Filter.typedYear(text).flatMap(year => changed(current, year)) match
          case Some(next) =>
            bad.set(false)
            refine(_ => next)
          case None => bad.set(true)
      }
    )

  private def published: HtmlElement =
    div(
      Classes.of(Class.F),
      label(forId := FiltersPanel.publishedFromId, "Published between"),
      div(
        Classes.of(Class.FPeriodEnds),
        publishedEnd(
          id = FiltersPanel.publishedFromId,
          caption = "Published from",
          shown = _.yearFrom,
          changed = (current, year) => current.published(start = year, end = current.yearTo)
        ),
        span(Classes.of(Class.Muted), "and"),
        publishedEnd(
          id = FiltersPanel.publishedToId,
          caption = "Published until",
          shown = _.yearTo,
          changed = (current, year) => current.published(start = current.yearFrom, end = year)
        )
      )
    )

  private def publishedEnd(
      id: String,
      caption: String,
      shown: Filter => Option[Year],
      changed: (Filter, Option[Year]) => Filter
  ): HtmlElement =
    input(
      typ := "text",
      Classes.of(Class.Field),
      idAttr := id,
      aria.label := caption,
      inputMode := "numeric",
      placeholder := "any",
      value <-- filter.map(current => shown(current).fold("")(year => Sidebar.written(year))),
      onChange.mapToValue.compose(_.withCurrentValueOf(filter)) --> { (text, current) =>
        refine(_ => changed(current, Filter.typedYear(text)))
      }
    )

  private def chipName(shown: Filter.Active): HtmlElement =
    val plain = span(FiltersPanel.chipText(shown))
    FiltersPanel
      .gazetteer(shown)
      .fold(plain)(id =>
        held.allowed[Permission.CatalogueRead].fold(plain)(allowed => PlacePicker.label(id, transport)(using allowed))
      )

  private def activeChip(shown: Filter.Active): HtmlElement =
    span(
      Classes.of(Class.Chip),
      FiltersPanel.status(shown).fold(emptyNode)(StatusBadge.dot),
      span(Classes.of(Class.Pfx), s"${shown.label}: "),
      chipName(shown),
      button(
        typ := "button",
        Classes.of(Class.ChipX),
        aria.label := s"Remove the filter ${shown.label}: ${FiltersPanel.chipText(shown)}",
        "×",
        onClick --> (_ => refine(_.dropping(shown, config.time)))
      )
    )

object FiltersPanel:
  def wordsId: String = "f-words"
  def periodFromId: String = "f-period-from"
  def periodToId: String = "f-period-to"
  def publishedFromId: String = "f-published-from"
  def publishedToId: String = "f-published-to"
  def moreId: String = "f-more"

  def moreSet(shown: Filter): Boolean =
    shown.yearFrom.isDefined || shown.yearTo.isDefined ||
      Vector(Filter.Chip.Field.Authors, Filter.Chip.Field.Statuses, Filter.Chip.Field.Tags)
        .exists(field => shown.chipsOf(field).nonEmpty)

  def status(shown: Filter.Active): Option[Source.Status] = shown match
    case Filter.Active.Chosen(chip) => ChipField.mark(chip)
    case Filter.Active.Period(_, _) | Filter.Active.Words(_) | Filter.Active.Title(_) | Filter.Active.Published(_, _) =>
      None

  def gazetteer(shown: Filter.Active): Option[Place.Id] = shown match
    case Filter.Active.Chosen(Filter.Chip.Gazetteer(id)) => Some(id)
    case Filter.Active.Chosen(_) | Filter.Active.Period(_, _) | Filter.Active.Words(_) | Filter.Active.Title(_) |
        Filter.Active.Published(_, _) =>
      None

  def chipText(shown: Filter.Active): String = shown match
    case Filter.Active.Chosen(chip) => ChipField.shown(chip.field, chip.text)
    case Filter.Active.Period(_, _) | Filter.Active.Words(_) | Filter.Active.Title(_) | Filter.Active.Published(_, _) =>
      shown.text
