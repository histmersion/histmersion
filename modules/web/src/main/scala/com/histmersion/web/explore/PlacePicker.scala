package com.histmersion
package web.explore

import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.settings.instance.UiConfig
import web.explore.Delay.settled
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.KeyboardEvent

final class PlacePicker(
    transport: Fetcher,
    config: UiConfig,
    filter: Signal[Filter],
    refine: (Filter => Filter) => Unit,
    hint: String
)(using Allowed[Permission.CatalogueRead]):
  private val typed: Var[String] = Var("")
  private val highlighted: Var[Option[Int]] = Var(None)
  private val offered: Var[Vector[Place.Hit]] = Var(Vector.empty)
  private val search: Request[PlacePicker.Asked, Vector[Place.Hit]] =
    Request.of(PlacesOperations, PlacesOperations.Search, transport)

  def element: HtmlElement =
    div(
      Classes.of(Class.ChipsHost),
      input(
        typ := "text",
        Classes.of(Class.Field),
        idAttr := PlacePicker.inputId,
        placeholder := hint,
        aria.label := "Add a gazetteer place",
        role := "combobox",
        aria.autoComplete := "list",
        aria.controls := PlacePicker.listId,
        aria.expanded <-- offered.signal.map(_.nonEmpty),
        aria.activeDescendant <-- highlighted.signal.map(_.fold("")(PlacePicker.optionId)),
        controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer),
        typed.signal.changes
          .settled(Delay.configured(config.debounce.suggestMs))
          .withCurrentValueOf(filter) --> { (text, current) =>
          highlighted.set(None)
          PlacePicker.asked(text, current, config) match
            case Some(asked) => search.run(asked)
            case None        => offered.set(Vector.empty)
        },
        search.state --> {
          case Loaded.Ready(hits) => offered.set(if PlacePicker.enough(typed.now(), config) then hits else Vector.empty)
          case Loaded.Failed(_) | Loaded.Garbled                       => offered.set(Vector.empty)
          case Loaded.Idle | Loaded.Loading(_) | Loaded.Unreachable(_) => ()
        },
        onKeyDown.compose(_.withCurrentValueOf(filter)) --> { (event, current) =>
          if event.key == "Backspace" && typed.now().isEmpty then
            current.chipsOf(Filter.Chip.Field.Gazetteers).lastOption.foreach(chip => refine(_.removing(chip)))
          else key(event)
        },
        onBlur --> (_ => highlighted.set(None))
      ),
      ul(
        Classes.of(Class.Suggest),
        role := "listbox",
        idAttr := PlacePicker.listId,
        Classes.when(offered.signal.map(_.isEmpty), Class.IsHidden),
        children <-- offered.signal.combineWith(highlighted.signal).map { (hits, active) =>
          hits.zipWithIndex.map((hit, index) => suggestion(hit, index, active.contains(index)))
        }
      )
    )

  private def key(event: KeyboardEvent): Unit = event.key match
    case "ArrowDown" =>
      event.preventDefault()
      highlighted.update(ChipField.moved(_, offered.now().size, ChipField.Step.Forward))
    case "ArrowUp" =>
      event.preventDefault()
      highlighted.update(ChipField.moved(_, offered.now().size, ChipField.Step.Back))
    case "Enter" =>
      event.preventDefault()
      highlighted.now().orElse(Option.when(offered.now().size == 1)(0)).flatMap(offered.now().lift).foreach(pick)
    case "Escape" =>
      typed.set("")
      offered.set(Vector.empty)
      highlighted.set(None)
    case _ => ()

  private def suggestion(hit: Place.Hit, index: Int, active: Boolean): HtmlElement =
    li(
      Classes.of(Class.SuggestItem),
      Classes.when(Val(active), Class.IsCurrent),
      role := "option",
      idAttr := PlacePicker.optionId(index),
      aria.selected := active,
      span(Sidebar.written(hit.label)),
      span(Classes.of(Class.Muted), PlacePicker.note(hit)),
      onMouseDown.preventDefault --> (_ => pick(hit))
    )

  private def pick(hit: Place.Hit): Unit =
    refine(_.adding(Filter.Chip.Gazetteer(hit.id)))
    typed.set("")
    offered.set(Vector.empty)
    highlighted.set(None)

object PlacePicker:
  def inputId: String = "f-place-search"

  def listId: String = "place-suggestions"

  def optionId(index: Int): String = s"$listId-$index"

  def enough(text: String, config: UiConfig): Boolean =
    Sidebar.written(config.placeSearchLetters).toIntOption.forall(letters => text.trim.length >= letters)

  type Asked = (Option[PlacesOperations.Query], Option[Year], Option[PlacesOperations.Limit])

  def asked(text: String, current: Filter, config: UiConfig): Option[Asked] =
    Option
      .when(enough(text, config))(Filter.present[PlacesOperations.Query](text))
      .flatten
      .map(query =>
        (
          Some(query),
          Option.when(current.from.isDefined || current.to.isDefined)(current.span(config.time).middle),
          Some(PlacesOperations.Limit.lift.rewrapped(config.facetSuggestions))
        )
      )

  def note(hit: Place.Hit): String =
    Vector(
      Sidebar.written(hit.kind),
      Year.span(start = hit.periodStart, end = hit.periodEnd),
      s"${Sidebar.written(hit.findings)} findings"
    ).filter(_.nonEmpty).mkString(" · ")

  def label(id: Place.Id, transport: Fetcher)(using Allowed[Permission.CatalogueRead]): HtmlElement =
    val shown = Request.of(PlacesOperations, PlacesOperations.Show, transport)
    span(
      child.text <-- shown.state.map(loaded => loaded.shown.fold(Sidebar.written(id))(named)),
      onMountCallback(_ => shown.run((id, None, None)))
    )

  def named(detail: Place.Detail): String = Sidebar.written(detail.place.label)
