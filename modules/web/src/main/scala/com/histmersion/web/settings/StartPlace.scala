package com.histmersion
package web.settings

import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.{Change, Field, Page, SettingsOperations, Write, Written}
import kernel.boundary.dom.DomValue
import web.explore.Filter
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.{Bounds, Camera, Latitude, Longitude, Position, Zoom}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

import scala.math.{floor, log, max, min, round}
import scala.math.BigDecimal.RoundingMode

final case class StartPlace(mode: StartPlace.Mode, at: Position, zoom: Zoom, label: String) derives CanEqual:
  def describe: String =
    val where = if label.trim.nonEmpty then label
    else
      s"${StartPlace.rounded(at.latitude.inDegrees)}, ${StartPlace
          .rounded(at.longitude.inDegrees)}"
    mode match
      case StartPlace.Mode.Last  => s"The first time, and in a new browser, it opens at $where."
      case StartPlace.Mode.Place => s"It opens at $where (zoom ${StartPlace.rounded(zoom.inLevels)})."

  def changes: Vector[Change] =
    Vector(
      "mode" -> mode.wire,
      "lat" -> StartPlace.rounded(at.latitude.inDegrees),
      "lon" -> StartPlace.rounded(at.longitude.inDegrees),
      "zoom" -> StartPlace.rounded(zoom.inLevels),
      "label" -> label
    ).flatMap((leaf, text) =>
      Settings
        .parsed[Field.Key](s"histmersion.ui.map-start.$leaf")
        .map(key => Change(key, Some(Change.Value.lift.carried(Draft.Text.entered(text)))))
    )

  def choosing(chosen: StartPlace.Mode): StartPlace = StartPlace(chosen, at, zoom, label)

object StartPlace:
  enum Legend(val classes: Vector[Class]) derives CanEqual:
    case Hidden extends Legend(Vector(Class.SrOnly))
    case Shown extends Legend(Vector.empty)

  enum Mode(val wire: String, val label: String) derives CanEqual:
    case Last extends Mode("last", "Where I last left it")
    case Place extends Mode("place", "At a place I choose")

  def anatolia: StartPlace =
    StartPlace(Mode.Last, Position.degrees(latitude = 37, longitude = 30), Zoom.level(5), "Anatolia")

  def of(page: Page): StartPlace =
    def leaf(name: String): Option[String] =
      page.sections
        .flatMap(_.fields)
        .find(field => text(field.key) == s"histmersion.ui.map-start.$name")
        .flatMap(field => field.effective.orElse(field.default))
        .map(value => text(Draft.Text.rendered(value)))
    val fallback = anatolia
    StartPlace(
      leaf("mode").flatMap(wire => Mode.values.find(_.wire == wire.trim)).getOrElse(fallback.mode),
      Position(
        leaf("lat").flatMap(Latitude.read).getOrElse(fallback.at.latitude),
        leaf("lon").flatMap(Longitude.read).getOrElse(fallback.at.longitude)
      ),
      leaf("zoom").flatMap(Zoom.read).getOrElse(fallback.zoom),
      leaf("label").getOrElse(fallback.label)
    )

  def rounded(value: Double): String =
    BigDecimal(value).setScale(4, RoundingMode.HALF_UP).bigDecimal.stripTrailingZeros.toPlainString

  def zoomFor(bounds: Bounds): Zoom =
    val span = max(
      bounds.east.inDegrees - bounds.west.inDegrees,
      (bounds.north.inDegrees - bounds.south.inDegrees) * 1.4
    )
    if span <= 0.01 then Zoom.level(9)
    else Zoom.level(max(2.0, min(10.0, floor(log(360.0 / span) / log(2)) + 1)))

  private def coordinatePair =
    """\[\s*(-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?)\s*,\s*(-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?)\s*[\],]""".r

  def bounds(geometry: String): Option[Bounds] =
    val pairs = coordinatePair.findAllMatchIn(geometry).toVector.flatMap { found =>
      for
        lon <- Option(found.group(1)).flatMap(_.toDoubleOption)
        lat <- Option(found.group(2)).flatMap(_.toDoubleOption)
        if lon >= -180 && lon <= 180 && lat >= -90 && lat <= 90
      yield (lon, lat)
    }
    Option.when(pairs.nonEmpty)(
      Bounds(
        west = Longitude.degrees(pairs.map(_._1).min),
        south = Latitude.degrees(pairs.map(_._2).min),
        east = Longitude.degrees(pairs.map(_._1).max),
        north = Latitude.degrees(pairs.map(_._2).max)
      )
    )

  def view(geometry: String): Option[(Position, Zoom)] =
    bounds(geometry).map(found =>
      (
        Position.degrees(
          latitude = (found.south.inDegrees + found.north.inDegrees) / 2,
          longitude = (found.west.inDegrees + found.east.inDegrees) / 2
        ),
        zoomFor(found)
      )
    )

  def card(
      page: Signal[Option[Page]],
      camera: Signal[Option[Camera]],
      held: Entitlements,
      transport: Fetcher,
      read: Request[Option[Field.Key], Page]
  ): HtmlElement =
    val choice = Var(anatolia)
    val saved = Var(anatolia)
    sectionTag(
      Classes.of(Class.SettingsCard),
      page --> (_.foreach { found =>
        val read = of(found)
        saved.set(read)
        choice.set(read)
      }),
      Settings.head("Where the map opens", Some("For everyone who opens Histmersion from this server.")),
      div(Classes.of(Class.SettingsCardBody), chooser(choice, camera, held, transport, Legend.Hidden)),
      div(
        Classes.of(Class.SettingsSave),
        held
          .allowed[Permission.SettingsWrite]
          .fold[HtmlElement](
            div(Classes.of(Class.PaneNote), "A key that may change settings is needed to change this.")
          ) { writable =>
            given Allowed[Permission.SettingsWrite] = writable
            val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
            val version = Var(Option.empty[Page.Version])
            div(
              page --> (found => version.set(found.map(_.version))),
              save.state --> {
                case Loaded.Ready(_) =>
                  saved.set(choice.now())
                  read.run(None)
                case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
              },
              div(
                Classes.of(Class.Toolbar),
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnPrimary),
                  "Save",
                  disabled <-- choice.signal
                    .combineWith(saved.signal, save.state)
                    .map((chosen, kept, writing) => chosen == kept || Sidebar.busy(writing)),
                  onClick --> (_ =>
                    save.run(
                      Write(
                        choice.now().changes,
                        version.now(),
                        Write.LiteralConsent(literal = false),
                        Write.Reload(literal = true)
                      )
                    )
                  )
                ),
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnGhost),
                  "Undo",
                  disabled <-- choice.signal.combineWith(saved.signal).map(_ == _),
                  onClick --> (_ => choice.set(saved.now()))
                )
              ),
              p(
                Classes.bound(save.state.map(Sidebar.statusClasses)),
                role := "status",
                child.text <-- save.state.map(Sidebar.line[Written](Settings.savedLine))
              )
            )
          }
      )
    )

  def chooser(
      choice: Var[StartPlace],
      camera: Signal[Option[Camera]],
      held: Entitlements,
      transport: Fetcher,
      shown: Legend
  ): HtmlElement =
    fieldSet(
      Classes.of(Class.StartPlace),
      legend(Classes.of(shown.classes*), "Where should the map open?"),
      Mode.values.toVector.map(mode =>
        label(
          Classes.of(Class.StartPlaceMode),
          input(
            typ := "radio",
            nameAttr := "general-start-mode",
            value := mode.wire,
            controlled(
              checked <-- choice.signal.map(_.mode == mode),
              onClick.mapTo(mode) --> (chosen => choice.update(_.choosing(chosen)))
            )
          ),
          " ",
          mode.label
        )
      ),
      held
        .allowed[Permission.CatalogueRead]
        .fold[HtmlElement](span())(allowed => finder(choice, camera, transport)(using allowed)),
      p(Classes.of(Class.Muted, Class.StartPlaceNow), child.text <-- choice.signal.map(_.describe))
    )

  private def finder(choice: Var[StartPlace], camera: Signal[Option[Camera]], transport: Fetcher)(using
      Allowed[Permission.CatalogueRead]
  ): HtmlElement =
    val typed = Var("")
    val hits = Var(Vector.empty[Place.Hit])
    val problem = Var(Option.empty[String])
    val picked = Var(Option.empty[Place.Hit])
    val search = Request.of(PlacesOperations, PlacesOperations.Search, transport)
    val show = Request.of(PlacesOperations, PlacesOperations.Show, transport)
    div(
      search.state --> {
        case Loaded.Ready(found) => hits.set(found)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      show.state --> {
        case Loaded.Ready(detail) =>
          picked.now().foreach { hit =>
            detail.geometry.flatMap(geometry => view(text(geometry))) match
              case Some((at, zoom)) =>
                choice.set(StartPlace(Mode.Place, at, zoom, text(hit.label)))
                problem.set(None)
                hits.set(Vector.empty)
                typed.set(text(hit.label))
              case None => problem.set(Some(s"${text(hit.label)} has no location on the map; choose another place."))
          }
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      div(
        Classes.of(Class.StartPlaceFind),
        input(
          typ := "search",
          Classes.of(Class.Field, Class.StartPlaceInput),
          aria.label := "A place the map opens at",
          placeholder := "Find a place: Anatolia, the Andes, Mali…",
          controlled(
            value <-- typed.signal,
            onInput.mapToValue --> { entered =>
              typed.set(entered)
              if entered.trim.length >= 2 then
                Filter
                  .present[PlacesOperations.Query](entered.trim)
                  .foreach(query => search.run((Some(query), None, Some(PlacesOperations.Limit(6)))))
              else hits.set(Vector.empty)
            }
          )
        ),
        child <-- camera.map(
          _.fold[HtmlElement](span())(seen =>
            button(
              typ := "button",
              Classes.of(Class.Btn),
              "Use the map's view now",
              onClick --> (_ =>
                choice.set(
                  StartPlace(
                    Mode.Place,
                    seen.centre,
                    Zoom.level(round(seen.zoom.inLevels * 10) / 10.0),
                    "the view I chose"
                  )
                )
              )
            )
          )
        ),
        ul(
          Classes.of(Class.StartPlaceHits),
          children <-- hits.signal.map(
            _.map(hit =>
              li(
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnBare),
                  text(hit.label),
                  span(Classes.of(Class.Muted), s" ${SettingControl.humanize(text(hit.kind))}"),
                  onClick --> { _ =>
                    picked.set(Some(hit))
                    show.run((hit.id, None, None))
                  }
                )
              )
            )
          )
        )
      ),
      child <-- problem.signal.map(
        _.fold[HtmlElement](span())(why => p(Classes.of(Class.Status, Class.StatusFailed), why))
      )
    )

  private def text[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
