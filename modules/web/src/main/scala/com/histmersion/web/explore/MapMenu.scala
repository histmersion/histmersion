package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.problem.Problem
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.search.Search
import api.personal.{Bookmark, Note, PersonalOperations, Target}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.{JsValue, Latitude, Longitude, MapColour, MapSurface, Position, Viewport, Zoom}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.library.MyLibrary
import web.windows.UiState

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{HTMLElement, Node as DomNode}

import scala.math.round

final class MapMenu(
    hash: HashState[UiState],
    transport: Fetcher,
    mounted: Var[Option[MapSurface]],
    ui: UiConfig,
    hovered: Var[Option[HoverCard]]
):
  private val surface: Signal[Option[MapSurface]] = mounted.signal
  private val pressed: Var[Option[MapSurface.Pressed]] = Var(None)
  private val composing: Var[Option[MapMenu.Here]] = Var(None)
  private val hold: Var[MapSurface.Hold] = Var(MapSurface.Hold.Free)
  private val said: Var[Option[String]] = Var(None)
  private val notesChanged: EventBus[Unit] = EventBus()

  val holding: Signal[MapSurface.Hold] = hold.signal

  def actions(): Unit =
    mounted.now().foreach { map =>
      val view = map.viewport
      composing.set(None)
      pressed.set(
        Some(
          MapSurface.Pressed(
            map.camera.centre,
            x = Viewport.Pixels.of(view.width.inPixels / 2),
            y = Viewport.Pixels.of(view.height.inPixels / 2)
          )
        )
      )
    }

  def element(held: Entitlements): HtmlElement =
    div(
      surface.flatMapSwitch(_.fold(EventStream.empty)(_.pressed)) --> { at =>
        composing.set(None)
        pressed.set(Some(at))
      },
      surface.combineWith(hold.signal) --> ((map, chosen) => map.foreach(_.hold(chosen))),
      menu(held),
      held.allowed[Permission.PersonalWrite].fold(emptyNode)(writing => composer(using writing)),
      notice,
      held.allowed[Permission.PersonalRead].fold(emptyNode)(reading => markers(using reading))
    )

  private def here(at: MapSurface.Pressed): Option[MapMenu.Here] =
    mounted.now().map(map => MapMenu.Here(at, map.camera.zoom, hash.now().filter))

  private def menu(held: Entitlements): HtmlElement =
    val writing = held.allowed[Permission.PersonalWrite]
    div(
      Classes.of(Class.MapMenu),
      Classes.when(pressed.signal.map(_.isEmpty), Class.IsHidden),
      role := "menu",
      aria.label := "This place on the map",
      inContext(box =>
        Seq(
          pressed.signal --> (shown => shown.foreach(at => MapMenu.place(box.ref, at))),
          pressed.signal.changes.delay(0) --> (shown => shown.foreach(_ => MapMenu.first(box.ref).foreach(_.focus()))),
          documentEvents(_.onKeyDown).filter(event => event.key == "Escape" && pressed.now().isDefined) -->
            (_ => pressed.set(None)),
          documentEvents(_.onPointerDown) --> { event =>
            event.target match
              case node: DomNode if !box.ref.contains(node) => pressed.set(None)
              case _                                        => ()
          }
        )
      ),
      writing.fold(emptyNode)(_ =>
        item("Add a note here", () => pressed.now().flatMap(here).foreach(spot => composing.set(Some(spot))))
      ),
      writing.fold(emptyNode)(allowed => bookmarkPlace(using allowed)),
      writing.fold(emptyNode)(allowed => bookmarkView(using allowed)),
      button(
        typ := "button",
        role := "menuitemcheckbox",
        Classes.of(Class.Btn, Class.BtnBlock),
        aria.checked <-- hold.signal.map(chosen => (chosen == MapSurface.Hold.Locked).toString),
        child.text <-- hold.signal.map(MapMenu.holdLabel),
        onClick --> { _ =>
          hold.update(_.toggled)
          said.set(Some(MapMenu.holdNotice(hold.now())))
          pressed.set(None)
        }
      )
    )

  private def item(label: String, act: () => Unit, extra: Modifier[HtmlElement]*): HtmlElement =
    button(
      typ := "button",
      role := "menuitem",
      Classes.of(Class.Btn, Class.BtnBlock),
      label,
      onClick --> { _ =>
        act()
        pressed.set(None)
      },
      extra
    )

  private def reported[A](loaded: Loaded[A], done: String): Unit =
    MapMenu.outcome(loaded, done).foreach(line => said.set(Some(line)))

  private def bookmarkPlace(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val add = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
    item(
      "Bookmark this place",
      () =>
        pressed.now().flatMap(here).foreach(spot => add.run(Bookmark.New(spot.place, None, Some(MapMenu.placeTitle)))),
      add.state --> (loaded => reported(loaded, "Bookmarked the place: it is in My library › Bookmarks."))
    )

  private def bookmarkView(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val add = Request.of(PersonalOperations, PersonalOperations.AddBookmark, transport)
    item(
      "Bookmark this view of the map",
      () =>
        val state = hash.now()
        add.run(Bookmark.New(MyLibrary.view(state), None, Some(MapMenu.viewTitle(state.filter))))
      ,
      add.state --> (loaded => reported(loaded, "Bookmarked the view: it is in My library › Bookmarks."))
    )

  private def composer(using Allowed[Permission.PersonalWrite]): HtmlElement =
    val add = Request.of(PersonalOperations, PersonalOperations.AddNote, transport)
    val text: Var[String] = Var("")
    div(
      Classes.of(Class.MapMenu, Class.MapNoteForm),
      Classes.when(composing.signal.map(_.isEmpty), Class.IsHidden),
      role := "dialog",
      aria.label := "A note on this place",
      inContext(box =>
        Seq(
          composing.signal --> { shown =>
            shown.foreach { spot =>
              text.set("")
              MapMenu.place(box.ref, spot.at)
            }
          },
          composing.signal.changes.delay(0) --> { shown =>
            shown.foreach(_ =>
              Option(box.ref.querySelector("textarea")).foreach {
                case field: HTMLElement => field.focus()
                case _                  => ()
              }
            )
          }
        )
      ),
      onKeyDown.filter(_.key == "Escape") --> (_ => composing.set(None)),
      textArea(
        Classes.of(Class.Field),
        aria.label := "Note",
        placeholder := "What is here?",
        controlled(value <-- text.signal, onInput.mapToValue --> text.writer)
      ),
      div(
        Classes.of(Class.BtnGroup),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnPrimary),
          "Save the note",
          disabled <-- text.signal.map(_.trim.isEmpty),
          onClick --> { _ =>
            for
              spot <- composing.now()
              written <- summon[DomValue[Note.Text]].read(text.now().trim).toOption
            do add.run(Note.New(spot.point, written, Some(MapMenu.placeTitle)))
          }
        ),
        button(typ := "button", Classes.of(Class.Btn), "Cancel", onClick --> (_ => composing.set(None)))
      ),
      add.state --> { loaded =>
        MapMenu.outcome(loaded, "The note is saved: it is in My library › Notes and on the map.").foreach { line =>
          said.set(Some(line))
          loaded match
            case Loaded.Ready(_) =>
              composing.set(None)
              notesChanged.emit(())
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
        }
      }
    )

  private def notice: HtmlElement =
    div(
      Classes.of(Class.MapNotice),
      Classes.when(said.signal.map(_.isEmpty), Class.IsHidden),
      role := "status",
      child <-- said.signal.map(_.fold(emptyNode)(line => span(line))),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon),
        aria.label := "Dismiss",
        "×",
        onClick --> (_ => said.set(None))
      )
    )

  private def markers(using Allowed[Permission.PersonalRead]): HtmlElement =
    val notes = Request.of(PersonalOperations, PersonalOperations.Notes, transport)
    val asked = (Some(Target.Kind.Point), None, None, Some(Note.Limit.lift.rewrapped(ui.events.mapLimit)))
    div(
      notesChanged.events --> (_ => notes.run(asked)),
      surface.combineWith(
        notes.state.map(_.shown.map(MapMenu.markers)),
        hash.current.map(_.layers.overlaid(PointLayers.Overlay.Notes)).distinct
      ) --> { (mounted, shown, on) =>
        for
          map <- mounted
          drawn <- if on then shown else Some(MapMenu.markers(Vector.empty))
        do
          map.counting(MapMenu.notesLayer)
          map.overlay(
            MapMenu.notesSource,
            drawn.toJs,
            MapMenu.layers(
              marker = MapColour.of(Token.NoteMarker, map.container),
              ring = MapColour.of(Token.Surface, map.container)
            )
          )
      },
      surface.flatMapSwitch(_.fold(EventStream.empty)(_.hovering(MapMenu.notesLayer))) --> { hit =>
        hovered.set(hit.flatMap { shown =>
          shown.features.headOption.map(properties =>
            HoverCard(
              title = properties.field("title").asText.getOrElse("Note"),
              note = properties.field("text").asText.getOrElse("A note on this place"),
              x = shown.x,
              y = shown.y
            )
          )
        })
      },
      onMountCallback(_ => notes.run(asked))
    )

object MapMenu:
  final case class Here(at: MapSurface.Pressed, zoom: Zoom, filter: Filter) derives CanEqual:
    def point: Target = MapMenu.point(at.at, zoom, from = filter.from, to = filter.to)

    def place: Target = MapMenu.point(at.at, zoom, from = None, to = None)

  val notesSource: MapSurface.SourceId = MapSurface.SourceId("hm-notes")
  val notesLayer: MapSurface.LayerId = MapSurface.LayerId("hm-notes-point")

  def placeTitle: Target.Title = Target.Title("Place on the map")

  def viewTitle(filter: Filter): Target.Title =
    val words = filter.words.map(words => summon[DomValue[Search.Words]].write(words))
    val period = Year.span(start = filter.from, end = filter.to)
    val named = Vector(words, Option(period).filter(_.nonEmpty)).flatten.mkString(" · ")
    Option
      .when(named.nonEmpty)(s"Map view: $named")
      .flatMap(text => summon[DomValue[Target.Title]].read(text).toOption)
      .getOrElse(Target.Title("Map view"))

  def point(at: Position, zoom: Zoom, from: Option[Year], to: Option[Year]): Target =
    val wrapped = at.wrapped
    Target(
      kind = Target.Kind.Point,
      id = None,
      lat = Some(Target.Latitude.lift.carried(wrapped.latitude)),
      lon = Some(Target.Longitude.lift.carried(wrapped.longitude)),
      zoom = Some(Target.Zoom.lift.carried(Zoom.level(round(zoom.inLevels * 10) / 10.0))),
      from = from,
      to = to,
      view = None
    )

  def holdLabel(hold: MapSurface.Hold): String = hold match
    case MapSurface.Hold.Free   => "Lock the map"
    case MapSurface.Hold.Locked => "Unlock the map"

  def holdNotice(hold: MapSurface.Hold): String = hold match
    case MapSurface.Hold.Locked => "The map is locked: it does not move until you unlock it."
    case MapSurface.Hold.Free   => "The map moves again."

  def outcome[A](loaded: Loaded[A], done: String): Option[String] = loaded match
    case Loaded.Ready(_)      => Some(done)
    case Loaded.Failed(error) =>
      Some(s"That was not saved: ${summon[DomValue[Problem.Text]].write(error.problems.head.text)}")
    case Loaded.Garbled                  => Some("That was not saved: the server's answer could not be read.")
    case Loaded.Unreachable(_)           => Some("That was not saved: the server does not answer.")
    case Loaded.Idle | Loaded.Loading(_) => None

  def markers(notes: Vector[Note]): JsValue =
    JsValue.record(
      "type" -> JsValue.Text("FeatureCollection"),
      "features" -> JsValue.Listed(notes.flatMap { note =>
        note.target.lat.zip(note.target.lon).map { (latitude, longitude) =>
          JsValue.record(
            "type" -> JsValue.Text("Feature"),
            "geometry" -> JsValue.record(
              "type" -> JsValue.Text("Point"),
              "coordinates" -> JsValue.listed(
                JsValue.Number(Longitude.lift.carried(longitude).inDegrees),
                JsValue.Number(Latitude.lift.carried(latitude).inDegrees)
              )
            ),
            "properties" -> JsValue.record(
              "id" -> JsValue.Text(summon[DomValue[Note.Id]].write(note.id)),
              "title" -> JsValue.Text(summon[DomValue[Target.Title]].write(note.title)),
              "text" -> JsValue.Text(summon[DomValue[Note.Text]].write(note.text))
            )
          )
        }
      })
    )

  def layers(marker: MapColour, ring: MapColour): Vector[JsValue] =
    Vector(
      JsValue.record(
        "id" -> JsValue.Text(notesLayer.name),
        "type" -> JsValue.Text("circle"),
        "source" -> JsValue.Text(notesSource.name),
        "paint" -> JsValue.record(
          "circle-color" -> marker.paint,
          "circle-radius" -> JsValue.Number(6),
          "circle-stroke-color" -> ring.paint,
          "circle-stroke-width" -> JsValue.Number(2)
        )
      )
    )

  def place(box: HTMLElement, at: MapSurface.Pressed): Unit =
    box.writeProperty(s"--${Token.MenuX.name}", at.x)
    box.writeProperty(s"--${Token.MenuY.name}", at.y)

  def first(box: HTMLElement): Option[HTMLElement] =
    Option(box.querySelector("button")).collect { case button: HTMLElement => button }
