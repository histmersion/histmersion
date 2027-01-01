package com.histmersion
package web.explore

import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.search.Search
import api.settings.instance.UiConfig
import web.explore.Delay.settled
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.KeyboardEvent

import java.util.Locale

final class PlacePicker(
    transport: Fetcher,
    config: UiConfig,
    filter: Signal[Filter],
    refine: (Filter => Filter) => Unit,
    hint: String
)(using Allowed[Permission.CatalogueRead]):
  private val typed: Var[String] = Var("")
  private val highlighted: Var[Option[Int]] = Var(None)
  private val offered: Var[Vector[PlacePicker.Offer]] = Var(Vector.empty)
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
          case Loaded.Ready(hits) =>
            val text = typed.now()
            offered.set(if PlacePicker.enough(text, config) then PlacePicker.offers(hits, text) else Vector.empty)
          case Loaded.Failed(_) | Loaded.Garbled =>
            val text = typed.now()
            offered.set(if PlacePicker.enough(text, config) then PlacePicker.offers(Vector.empty, text)
            else Vector.empty)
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
        children <-- offered.signal.combineWith(highlighted.signal).map { (offers, active) =>
          offers.zipWithIndex.map((offer, index) => suggestion(offer, index, active.contains(index)))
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
      PlacePicker.entered(offered.now(), highlighted.now(), typed.now()).foreach(pick)
    case "Escape" =>
      typed.set("")
      offered.set(Vector.empty)
      highlighted.set(None)
    case _ => ()

  private def suggestion(offer: PlacePicker.Offer, index: Int, active: Boolean): HtmlElement =
    val chosen = Seq[Modifier[HtmlElement]](
      Classes.of(Class.SuggestItem),
      Classes.when(Val(active), Class.IsCurrent),
      role := "option",
      idAttr := PlacePicker.optionId(index),
      aria.selected := active,
      onMouseDown.preventDefault --> (_ => pick(offer))
    )
    offer match
      case PlacePicker.Offer.Hit(hit) =>
        li(
          chosen,
          span(
            Sidebar.written(hit.label),
            if PlacePicker.contested(hit) then
              span(Classes.of(Class.Contested), title := "disputed extent", " (contested)")
            else emptyNode
          ),
          span(Classes.of(Class.Muted), PlacePicker.note(hit))
        )
      case PlacePicker.Offer.Text(words) =>
        li(
          chosen,
          Classes.of(Class.TextFallback),
          span(s"text: \"${Sidebar.written(words)}\""),
          span(Classes.of(Class.Muted), "match the region name")
        )

  private def pick(offer: PlacePicker.Offer): Unit =
    refine(_.adding(offer.chip))
    typed.set("")
    offered.set(Vector.empty)
    highlighted.set(None)

object PlacePicker:
  enum Offer derives CanEqual:
    case Hit(hit: Place.Hit)
    case Text(words: Search.Place)

    def chip: Filter.Chip = this match
      case Hit(hit)   => Filter.Chip.Gazetteer(hit.id)
      case Text(text) => Filter.Chip.Place(text)

  def offers(hits: Vector[Place.Hit], text: String): Vector[Offer] =
    hits.map(Offer.Hit(_)) ++ Filter.present[Search.Place](text).map(Offer.Text(_)).toVector

  def entered(offers: Vector[Offer], highlighted: Option[Int], text: String): Option[Offer] =
    highlighted.flatMap(offers.lift).orElse(Filter.present[Search.Place](text).map(Offer.Text(_)))

  def contested(hit: Place.Hit): Boolean =
    Sidebar.written(hit.contested) == "true" &&
      !Sidebar.written(hit.label).toLowerCase(Locale.ROOT).contains("contested")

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
      child <-- shown.state.map(loaded =>
        if loaded.shown.exists(disputed) then
          span(Classes.of(Class.Contested), title := "disputed extent", " (contested)")
        else emptyNode
      ),
      onMountCallback(_ => shown.run((id, None, None)))
    )

  def named(detail: Place.Detail): String = Sidebar.written(detail.place.label)

  def disputed(detail: Place.Detail): Boolean =
    Sidebar.written(detail.contested) == "true" &&
      !Sidebar.written(detail.place.label).toLowerCase(Locale.ROOT).contains("contested")
