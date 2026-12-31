package com.histmersion
package web.explore

import api.catalogue.events.{Event, EventsOperations}
import api.catalogue.places.Place
import api.kernel.operation.Permission
import api.kernel.problem.Problem
import api.kernel.style.{Class, Token}
import api.library.Citekey
import api.library.search.{Search, SearchOperations, Spot}
import api.media.assets.Asset
import api.media.pictures.{Picture, PictureOperations}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.Delay.settled
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.{Camera, JsValue, MapColour, MapSurface, Position, Viewport, Zoom}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.layout.Sheet
import web.shell.Preview
import web.widgets.Icon
import web.windows.{Px, UiState, WindowKey}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{window as domWindow, Element as DomElement, HTMLElement}

import java.util.Locale

final class PointPanel(
    hash: HashState[UiState],
    transport: Fetcher,
    mountedSurface: Var[Option[MapSurface]],
    ui: UiConfig,
    entitlements: Signal[Entitlements],
    hovered: Var[Option[HoverCard]],
    open: WindowKey => Unit,
    pictured: Var[Option[Pictured]],
    picked: Var[Option[Pick]],
    zoomed: EventStream[Pick],
    activated: EventStream[MapPoints],
    playback: Signal[Option[Playback]]
)(using Allowed[Permission.CatalogueRead]):
  private val pinned: Var[Option[Preview.Anchored]] = Var(None)
  private val findings: Var[List[MapPoints]] = Var(Nil)
  private val pictures: Var[List[MapPoints]] = Var(Nil)
  private val tiled: Var[List[MapPoints]] = Var(Nil)
  private val drawn: Var[Vector[MapPoints]] = Var(Vector.empty)
  private val available: Var[Vector[MapPoints]] = Var(Vector.empty)
  private val mediaFacets: Var[Option[Picture.Facets]] = Var(None)
  private val clouds: Var[Vector[PointCloud]] = Var(Vector.empty)
  private val camera: Var[Option[Camera]] = Var(None)
  private val expanded: Var[Set[MapPoints.Key]] = Var(Set.empty)
  private val popup: Var[Option[MapPoints]] = Var(None)
  private val enlarged: Var[Option[Pictured]] = Var(None)
  private val events: Request[EventsOperations.ListInput, Event.Geo.List] =
    Request.of(EventsOperations, EventsOperations.Geo, transport)
  private val layers = hash.current.map(_.layers).distinct
  private val filter = hash.current.map(_.filter.asking).distinct
  private val period = filter.map(_.span(ui.time)).distinct
  private val view = filter.map(PointLayers.View.of).distinct
  private val surface = mountedSurface.signal
  private val configured = Viewport.Pixels.of(summon[DomValue[UiConfig.Pixels]].write(ui.markerRadius).toDouble)

  private def span: Regions = hash.now().filter.span(ui.time)

  def toggles: HtmlElement =
    div(
      Classes.of(Class.LayerToggles),
      kindGroup(PointLayers.Kind.Findings),
      overlayGroup(PointLayers.Overlay.Boundaries, Icon.Region, Some(statesChoice)),
      kindGroup(PointLayers.Kind.Sites),
      kindGroup(PointLayers.Kind.Pictures),
      kindGroup(PointLayers.Kind.Events),
      overlayGroup(PointLayers.Overlay.Notes, Icon.Note, None)
    )

  private def toggle(icon: Icon, name: String, on: Signal[Boolean], flip: () => Unit): HtmlElement =
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnToggle),
      Classes.when(on, Class.IsCurrent),
      aria.pressed <-- on.map(_.toString),
      title := name,
      icon.element,
      name,
      onClick --> (_ => flip())
    )

  private def overlayGroup(overlay: PointLayers.Overlay, icon: Icon, options: Option[HtmlElement]): HtmlElement =
    val on = layers.map(_.overlaid(overlay)).distinct
    div(
      Classes.of(Class.LayerGroup),
      role := "group",
      aria.label := overlay.label,
      toggle(icon, overlay.label, on, () => hash.update(_.layered(_.toggleOverlay(overlay)))),
      options.fold(emptyNode)(shown =>
        div(Classes.of(Class.LayerOptions), Classes.when(on.map(!_), Class.IsHidden), shown)
      )
    )

  private def statesChoice: HtmlElement =
    label(
      Classes.of(Class.LayerField),
      "States shown",
      select(
        Classes.of(Class.Field),
        title := PointLayers.statesHelp,
        PointLayers.States.values.toVector.map(states =>
          option(value := states.wire, states.label, selected <-- layers.map(_.states == states))
        ),
        onChange.mapToValue --> (wire =>
          PointLayers.States.read(wire).foreach(states => hash.update(_.layered(_.picking(states))))
        )
      )
    )

  private def kindGroup(kind: PointLayers.Kind): HtmlElement =
    val on = layers.map(_.visible(kind)).distinct
    div(
      Classes.of(Class.LayerGroup),
      role := "group",
      aria.label := PointPanel.layerLabel(kind),
      toggle(PointPanel.layerIcon(kind), PointPanel.layerLabel(kind), on, () => hash.update(_.layered(_.toggle(kind)))),
      div(
        Classes.of(Class.LayerOptions),
        Classes.when(on.map(!_), Class.IsHidden),
        PointLayers.Field.values.toVector.filter(_.kind == kind).map { field =>
          select(
            Classes.of(Class.Field),
            aria.label := field.label,
            option(value := "", s"${field.label.toLowerCase(Locale.ROOT)}: all"),
            children <-- available.signal.combineWith(layers, mediaFacets.signal).map { (points, chosen, facets) =>
              val seen = points
                .filter(_.kind == kind)
                .flatMap(_.properties.field(field.property).asText)
                .flatMap(PointLayers.Word.read)
              val offered = field match
                case PointLayers.Field.Provider =>
                  facets.toVector
                    .flatMap(_.providers)
                    .map(_.key)
                    .map(summon[DomValue[Picture.Filter]].write)
                    .flatMap(PointLayers.Word.read)
                case PointLayers.Field.License =>
                  facets.toVector
                    .flatMap(_.licences)
                    .map(_.key)
                    .map(summon[DomValue[Picture.Filter]].write)
                    .flatMap(PointLayers.Word.read)
                case PointLayers.Field.SourceKind =>
                  Spot.Kind.values.toVector
                    .flatMap(kind => PointLayers.Word.read(kind.toString.toLowerCase(Locale.ROOT)))
                case PointLayers.Field.MediaKind =>
                  Asset.Kind.values.toVector
                    .flatMap(kind => PointLayers.Word.read(kind.toString.toLowerCase(Locale.ROOT)))
                case PointLayers.Field.EventKind => Vector(PointLayers.Word("natural"), PointLayers.Word("human"))
                case PointLayers.Field.EventTier =>
                  Vector(PointLayers.Word("attested"), PointLayers.Word("catalogue"))
                case PointLayers.Field.SiteType => SiteKind.values.toVector.map(_.word)
              (seen ++ offered ++ chosen.filters.get(field)).distinct
                .sortBy(_.text)
                .map(word => option(value := word.text, PointPanel.optionLabel(field, word)))
            },
            value <-- layers.map(_.filters.get(field).fold("")(_.text)),
            onChange.mapToValue --> (text => hash.update(_.layered(_.selecting(field, PointLayers.Word.read(text)))))
          )
        },
        if kind.undatable then undatedChoice(kind) else emptyNode
      )
    )

  private def undatedChoice(kind: PointLayers.Kind): HtmlElement =
    val dated = view.map(_ == PointLayers.View.Period)
    label(
      Classes.of(Class.LayerCheck),
      title <-- dated.map(inPeriod => if inPeriod then PointPanel.periodOnlyDated else ""),
      input(
        typ := "checkbox",
        disabled <-- dated,
        controlled(
          checked <-- layers.map(_.undated.contains(kind)),
          onClick.mapToChecked --> (on =>
            hash.update(_.layered(_.dating(kind, if on then PointLayers.Undated.Shown else PointLayers.Undated.Hidden)))
          )
        )
      ),
      s"Also show ${kind.label.toLowerCase(Locale.ROOT)} with no known date"
    )

  def element: HtmlElement =
    div(
      MapKey.element(layers, period, view),
      proxies,
      child <-- popup.signal.map(_.fold(emptyNode)(point => popupView(point))),
      child <-- pictured.signal.map(_.fold(emptyNode)(shown => pictureView(shown))),
      child <-- pinned.signal.combineWith(entitlements).map((at, held) => at.fold(emptyNode)(pinnedView(_, held))),
      zoomed --> (pick => closer(pick.members)),
      activated --> (point => activate(point, None)),
      child <-- entitlements.map(_.allowed[Permission.LibraryRead]).distinctBy(_.isDefined).map {
        case Some(allowed) => findingRequests(using allowed)
        case None          => div(onMountCallback(_ => findings.set(Nil)))
      },
      child <-- entitlements.map(_.allowed[Permission.MediaRead]).distinctBy(_.isDefined).map {
        case Some(allowed) => mediaRequests(using allowed)
        case None          => div(onMountCallback(_ => pictures.set(Nil)))
      },
      surface.combineWith(layers, entitlements, period, view) --> { (held, chosen, heldPermissions, _, seen) =>
        tiled.set(Nil)
        held.foreach { mounted =>
          Vector(PointLayers.Kind.Sites, PointLayers.Kind.Events).foreach(kind =>
            PointTiles.attach(mounted, kind, span, chosen, ui.mapTiles, seen)
          )
          if heldPermissions.allowed[Permission.MediaRead].isDefined then
            PointTiles.attach(mounted, PointLayers.Kind.Pictures, span, chosen, ui.mapTiles, seen)
          else mounted.clear(PointTiles.source(PointLayers.Kind.Pictures))
        }
        expanded.set(Set.empty)
        popup.set(None)
        pictured.set(None)
        pinned.set(None)
        picked.set(None)
        hovered.set(None)
      },
      child <-- events.state.map {
        case Loaded.Ready(value) =>
          p(
            Classes.of(Class.Status),
            s"Events: ${summon[DomValue[Event.Geo.List.Unplaced]].write(value.unplaced)} unplaced · ${summon[DomValue[Event.Geo.List.Imprecise]].write(value.imprecise)} imprecise"
          )
        case Loaded.Failed(error) =>
          p(
            Classes.of(Class.Status, Class.StatusFailed),
            summon[DomValue[Problem.Text]].write(error.problems.head.text)
          )
        case Loaded.Unreachable(_) => p(Classes.of(Class.Status), "The server does not answer.")
        case Loaded.Garbled        => p(Classes.of(Class.Status, Class.StatusFailed), "The events could not be read.")
        case Loaded.Idle | Loaded.Loading(_) => emptyNode
      },
      layers.combineWith(period) --> { (chosen, _) =>
        if chosen.visible(PointLayers.Kind.Events) then
          events.run(PointTiles.events(span, chosen, Some(PointPanel.countsOnly)))
      },
      surface.flatMapSwitch(
        _.fold(EventStream.empty)(mounted => EventStream.merge(mounted.idle, mounted.moved.mapTo(())))
      ) --> { _ =>
        mountedSurface.now().foreach { mounted =>
          val points =
            Vector(PointLayers.Kind.Sites, PointLayers.Kind.Events, PointLayers.Kind.Pictures).flatMap { kind =>
              mounted.rendered(Vector(PointTiles.layer(kind))).flatMap(feature => MapPoints.rendered(kind, feature))
            }
          if points.toList != tiled.now() then tiled.set(points.toList)
          if !camera.now().contains(mounted.camera) then camera.set(Some(mounted.camera))
        }
      },
      findings.signal.combineWith(
        pictures.signal,
        tiled.signal,
        layers,
        surface,
        expanded.signal,
        camera.signal,
        period.combineWith(playback).map((_, played) => played),
        view
      ) --> { (found, media, tiles, chosen, held, spread, _, played, seen) =>
        held.foreach { mounted =>
          val view = mounted.viewport
          available.set((found ++ media ++ tiles).toVector)
          val merged = MapPoints.merged(untiled = (found ++ media).toVector, tiled = tiles.toVector)
          val chosenPoints = played match
            case Some(playing) =>
              MapPoints.selected(merged, chosen, span, PointLayers.View.Period).flatMap(playing.shown)
            case None => MapPoints.selected(merged, chosen, span, seen)
          val points = chosenPoints.filter(point => view.bounds.contains(point.at))
          drawn.set(points)
          val radius = PointPanel.markerRadius(mounted.container).getOrElse(configured)
          val grouped = PointCloud.grouped(points, view, radius)
          clouds.set(grouped)
          val ink: MapColour = MapColour.of(Token.Ink, mounted.container)
          val halo: MapColour = MapColour.of(Token.MarkerHalo, mounted.container)
          mounted.glyphs(MarkerGlyph.values.toVector.map(_.drawn), halo)
          val palette = MarkerPalette(
            PeriodRamp.read(PeriodRamp.tokens.map(token => MapColour.of(token, mounted.container).css)),
            span,
            MarkerPalette.pictureTokens.map { (kind, token) =>
              kind -> PeriodRamp.Colour.written(MapColour.of(token, mounted.container).css)
            }.toMap
          )
          PointCloud.Paint
            .read(mounted.container)
            .foreach(paint =>
              mounted.overlay(
                PointCloud.source,
                PointCloud.collection(grouped, view, radius, spread, palette).toJs,
                PointCloud.layers(ink = ink, halo = halo, paint)
              )
            )
        }
      },
      surface.flatMapSwitch(_.fold(EventStream.empty)(_.hovering(PointCloud.fill))) --> { event =>
        hovered.set(event.flatMap { hit =>
          hit.features.headOption.map { properties =>
            HoverCard(
              title = properties.field("label").asText.getOrElse("Nearby points"),
              note = MapPoints.hover(properties),
              x = hit.x,
              y = hit.y,
              item = HoverCard.target(properties)
            )
          }
        })
      },
      surface.flatMapSwitch(_.fold(EventStream.empty)(_.clicking(PointCloud.fill))) --> { hit =>
        val at = PointPanel.Pressed(x = hit.x, y = hit.y)
        hit.features.headOption.foreach { properties =>
          properties.field("clusterKey").asText match
            case Some(key) => clouds.now().find(_.key == MapPoints.Key.read(key)).foreach(chosen(_, Some(at)))
            case None      =>
              properties
                .field("pointKey")
                .asText
                .foreach(key => drawn.now().find(_.key.text == key).foreach(activate(_, Some(at))))
        }
      }
    )

  private def chosen(cloud: PointCloud, at: Option[PointPanel.Pressed]): Unit = cloud.members match
    case Vector(one) => activate(one, at)
    case members     =>
      if Pick.listable(members, PointPanel.most(ui)) then
        expanded.update(_ + cloud.key)
        pinned.set(None)
        picked.set(Some(Pick(title = s"${Pick.summary(members)} in this cluster", members = members)))
        hash.update(state => (if state.sheet == Sheet.Peek then state.sheeted(_ => Sheet.Half) else state).unpresented)
      else closer(members)

  private def closer(members: Vector[MapPoints]): Unit =
    PointPanel.centre(members).foreach { centre =>
      mountedSurface.now().foreach { mounted =>
        mounted.jump(Camera(centre, Zoom.level(mounted.camera.zoom.inLevels + 2)), MapSurface.Motion.Still)
      }
    }

  private def activate(point: MapPoints, at: Option[PointPanel.Pressed]): Unit =
    if point.weight > 1 then
      mountedSurface.now().foreach { mounted =>
        mounted.jump(Camera(point.at, Zoom.level(mounted.camera.zoom.inLevels + 1)), MapSurface.Motion.Still)
      }
    else
      point.kind match
        case PointLayers.Kind.Pictures =>
          popup.set(None)
          pictured.set(Some(Pictured.of(point)))
        case PointLayers.Kind.Sites  => PointPanel.place(point).foreach(site(_, at))
        case PointLayers.Kind.Events =>
          PointPanel.event(point).foreach(id => pin(Preview.Item.Event(id), at))
        case PointLayers.Kind.Findings =>
          pictured.set(None)
          popup.set(Some(point))

  private def site(id: Place.Id, at: Option[PointPanel.Pressed]): Unit =
    val chip = Filter.Chip.Gazetteer(id)
    val item = Preview.Item.Place(id)
    val chosenNow = !hash.now().filter.chips.contains(chip)
    hash.update { state =>
      val filtered = state.filtered(shown => if chosenNow then shown.adding(chip) else shown.removing(chip))
      if chosenNow then filtered.presenting(item)
      else if filtered.detail.contains(item) then filtered.unpresented
      else filtered
    }
    if chosenNow then pin(item, at) else pinned.set(None)

  private def pin(item: Preview.Item, at: Option[PointPanel.Pressed]): Unit =
    at.flatMap(spot => mountedSurface.now().map(mounted => PointPanel.anchored(item, spot, mounted.container))) match
      case Some(anchored) => pinned.set(Some(anchored))
      case None           => hash.update(_.presenting(item))

  private def pinnedView(at: Preview.Anchored, held: Entitlements): HtmlElement =
    val card: Var[Option[Preview.Card]] = Var(None)
    div(
      Classes.of(Class.PreviewCard, Class.IsPinned),
      role := "dialog",
      aria.label := "Pinned card",
      onMountCallback { context =>
        Preview.place(context.thisNode.ref, at)
        Preview.fetch(transport, at.item, held)(found => card.set(Some(found)))
      },
      onKeyDown.filter(_.key == "Escape").stopPropagation --> (_ => pinned.set(None)),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon, Class.PreviewClose),
        aria.label := "Close the card",
        "×",
        onClick --> (_ => pinned.set(None))
      ),
      child <-- card.signal.map(_.fold(p(Classes.of(Class.Muted), "Loading…"))(Preview.view))
    )

  private def proxies: HtmlElement =
    div(
      Classes.of(Class.PointProxies),
      role := "group",
      aria.label := "Map points",
      children <-- clouds.signal.split(_.key) { (_, _, cloud) =>
        button(
          Classes.of(Class.Btn),
          typ := "button",
          child.text <-- cloud.map(_.title),
          onFocus(_.sample(cloud)) --> (shown =>
            hovered.set(
              Some(
                HoverCard(
                  title = shown.title,
                  note = shown.members.headOption.fold("Nearby points")(_.note),
                  x = Viewport.Pixels.of(shown.centre.x.number),
                  y = Viewport.Pixels.of(shown.centre.y.number),
                  item = shown.members match
                    case Vector(one) => HoverCard.target(one.feature.field("properties"))
                    case _           => None
                )
              )
            )
          ),
          onBlur --> (_ => hovered.set(None)),
          onClick(_.sample(cloud)) --> (shown => chosen(shown, Some(PointPanel.Pressed.at(shown))))
        )
      },
      children <-- clouds.signal
        .combineWith(expanded.signal)
        .map((shown, spread) => shown.filter(cloud => spread.contains(cloud.key)).flatMap(_.members))
        .split(_.key) { (_, _, point) =>
          button(
            Classes.of(Class.Btn),
            typ := "button",
            child.text <-- point.map(_.title),
            onFocus(_.sample(point)) --> (shown =>
              hovered.set(
                Some(
                  HoverCard(
                    title = shown.title,
                    note = shown.note,
                    x = Viewport.Pixels.of(0),
                    y = Viewport.Pixels.of(0),
                    item = HoverCard.target(shown.feature.field("properties"))
                  )
                )
              )
            ),
            onBlur --> (_ => hovered.set(None)),
            onClick(_.sample(point)) --> (shown =>
              activate(shown, clouds.now().find(_.members.exists(_.key == shown.key)).map(PointPanel.Pressed.at))
            )
          )
        }
    )

  private def popupView(point: MapPoints): HtmlElement =
    div(
      Classes.of(Class.PointPopup),
      role := "dialog",
      aria.label := point.title,
      button(Classes.of(Class.Btn), typ := "button", "Close", onClick --> (_ => popup.set(None))),
      onKeyDown.filter(_.key == "Escape").stopPropagation --> (_ => popup.set(None)),
      div(
        h3(point.title),
        p(point.note),
        point.properties.field("citekey").asText.flatMap(summon[DomValue[Citekey]].read(_).toOption).fold(emptyNode) {
          citekey =>
            div(
              Classes.of(Class.Toolbar),
              div(
                Classes.of(Class.BtnGroup),
                button(
                  Classes.of(Class.Btn),
                  typ := "button",
                  "Source",
                  onClick --> (_ => open(WindowKey.Source(citekey)))
                ),
                button(
                  Classes.of(Class.Btn),
                  typ := "button",
                  "Citation graph",
                  onClick --> (_ => open(WindowKey.Graph(citekey)))
                )
              )
            )
        }
      )
    )

  private def pictureView(shown: Pictured): HtmlElement =
    div(
      Classes.of(Class.PointPopup),
      role := "dialog",
      aria.label := shown.title,
      button(Classes.of(Class.Btn), typ := "button", "Close", onClick --> (_ => pictured.set(None))),
      onKeyDown.filter(_.key == "Escape").stopPropagation --> (_ => pictured.set(None)),
      MediaPopup.element(shown, citekey => open(WindowKey.Source(citekey)), value => enlarged.set(Some(value)))
    )

  private def findingRequests(using Allowed[Permission.LibraryRead]): HtmlElement =
    val request = Request.of(SearchOperations, SearchOperations.Spots, transport)
    val view: Var[Option[Filter.Box]] = Var(None)
    val most = Search.Count.lift.carried(ui.events.mapLimit)
    div(
      surface.flatMapSwitch(
        _.fold(EventStream.empty)(mounted =>
          EventStream
            .merge(EventStream.fromValue(()), mounted.moved.mapTo(()).settled(Delay.configured(ui.viewportDebounceMs)))
            .map(_ => mounted.viewport.bounds)
            .filter(!_.collapsed)
            .map(Filter.Box.of)
        )
      ) --> (box => view.set(Some(box))),
      filter
        .combineWith(view.signal)
        .map((shown, framed) => framed.map(box => PointPanel.spotsAsked(shown, box, ui.time, most)))
        .distinct --> (_.foreach(request.run)),
      request.state --> {
        case Loaded.Ready(page)                                      => findings.set(PointPanel.spotted(page).toList)
        case Loaded.Failed(_) | Loaded.Garbled                       => findings.set(Nil)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Unreachable(_) => ()
      }
    )

  private def mediaRequests(using Allowed[Permission.MediaRead]): HtmlElement =
    val request = Request.of(PictureOperations, PictureOperations.Geo, transport)
    val facets = Request.of(PictureOperations, PictureOperations.Facets, transport)
    div(
      request.state --> { loaded => pictures.set(loaded.shown.toList.flatten.map(MapPoints.picture)) },
      facets.state.map(_.shown) --> mediaFacets.writer,
      layers.combineWith(period) --> { (chosen, _) =>
        if chosen.visible(PointLayers.Kind.Pictures) then
          request.run(
            (
              (
                chosen.filters
                  .get(PointLayers.Field.MediaKind)
                  .flatMap(word => Asset.Kind.values.find(_.toString.equalsIgnoreCase(word.text))),
                chosen.filters.get(PointLayers.Field.Provider).map(word => Picture.Filter.lift.rewrapped(word)),
                chosen.filters.get(PointLayers.Field.License).map(word => Picture.Filter.lift.rewrapped(word)),
                Some(span.from),
                Some(span.to)
              ),
              None
            )
          )
        else pictures.set(Nil)
      },
      child <-- enlarged.signal.map(
        _.fold(emptyNode)(point => MediaPopup.lightbox(point, transport, () => enlarged.set(None)))
      ),
      onMountCallback(_ => facets.run(()))
    )

object PointPanel:
  final case class Pressed(x: Viewport.Pixels, y: Viewport.Pixels) derives CanEqual

  object Pressed:
    def at(cloud: PointCloud): Pressed =
      Pressed(x = Viewport.Pixels.of(cloud.centre.x.number), y = Viewport.Pixels.of(cloud.centre.y.number))

  def most(ui: UiConfig): Int = Preview.capacity(ui)

  def centre(members: Vector[MapPoints]): Option[Position] =
    Option.when(members.nonEmpty)(
      Position.degrees(
        latitude = members.map(_.at.latitude.inDegrees).sum / members.size,
        longitude = members.map(_.at.longitude.inDegrees).sum / members.size
      )
    )

  private def read[T](point: MapPoints, name: String)(using dom: DomValue[T]): Option[T] =
    point.properties.field(name).asText.flatMap(text => dom.read(text).toOption)

  def place(point: MapPoints): Option[Place.Id] =
    Option.when(point.kind == PointLayers.Kind.Sites)(read[Place.Id](point, "id")).flatten

  def event(point: MapPoints): Option[Event.Id] =
    Option.when(point.kind == PointLayers.Kind.Events)(read[Event.Id](point, "id")).flatten

  def anchored(item: Preview.Item, spot: Pressed, container: HTMLElement): Preview.Anchored =
    val box = container.getBoundingClientRect()
    Preview.Anchored(item, x = Px.of(box.left + spot.x.inPixels), y = Px.of(box.top + spot.y.inPixels))

  def markerRadius(element: DomElement): Option[Viewport.Pixels] =
    domWindow
      .getComputedStyle(element)
      .getPropertyValue(s"--${Token.MarkerR.name}")
      .trim
      .toDoubleOption
      .filter(_ > 0)
      .map(Viewport.Pixels.of)

  def countsOnly: EventsOperations.Limit = EventsOperations.Limit(1)

  def layerLabel(kind: PointLayers.Kind): String = kind match
    case PointLayers.Kind.Findings => "Sources"
    case PointLayers.Kind.Sites    => "Sites"
    case PointLayers.Kind.Events   => "Events"
    case PointLayers.Kind.Pictures => "Media"

  def layerIcon(kind: PointLayers.Kind): Icon = kind match
    case PointLayers.Kind.Findings => Icon.PointFinding
    case PointLayers.Kind.Sites    => Icon.PointSite
    case PointLayers.Kind.Events   => Icon.PointEvent
    case PointLayers.Kind.Pictures => Icon.PointMedia

  def periodOnlyDated: String = "A chosen period shows only what is dated within it."

  def optionLabel(field: PointLayers.Field, word: PointLayers.Word): String = field match
    case PointLayers.Field.SiteType => SiteKind.label(word)
    case PointLayers.Field.SourceKind | PointLayers.Field.EventKind | PointLayers.Field.EventTier |
        PointLayers.Field.MediaKind | PointLayers.Field.Provider | PointLayers.Field.License =>
      word.text

  def spotsAsked(shown: Filter, view: Filter.Box, time: UiConfig.Time, most: Search.Count): Spot.Asked =
    val span = shown.span(time)
    val chosen = PointLayers.View.of(shown) == PointLayers.View.Period
    val onTheMap = shown.scope == Filter.Scope.InView
    Spot.Asked(
      shown
        .during(start = Option.when(chosen)(span.from), end = Option.when(chosen)(span.to))
        .framed(Option.when(onTheMap)(view))
        .asked(limit = Option.when(onTheMap)(most), offset = None),
      None
    )

  def spotted(page: Spot.Page): Vector[MapPoints] =
    page.hits.zipWithIndex
      .flatMap { (spot, index) =>
        MapPoints
          .finding(spot)
          .map(point =>
            MapPoints(
              point.kind,
              point.at,
              point.properties.updated("id", JsValue.Text(MapPoints.Key.page(page.offset, index).text))
            )
          )
      }
      .distinctBy(_.key)
