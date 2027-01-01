package com.histmersion
package web.explore

import api.basemap.{Basemap, BasemapOperations}
import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.media.pictures.Picture
import api.settings.instance.{InstanceOperations, UiConfig}
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.Delay.settled
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.{Camera, Latitude, Longitude, MapColour, MapSurface, Position, SystemMotion, Viewport, Zoom}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.layout.{Drawer, MobileChrome}
import web.shell.{Preview, Route, SettingsSection, Shell}
import web.widgets.Icon
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{HTMLElement, Node}

final class ExplorePage(
    hash: HashState[UiState],
    transport: Fetcher,
    system: Signal[SystemMotion],
    open: WindowKey => Unit,
    chrome: MobileChrome,
    go: Route => Unit
):
  private val drawn: Var[Vector[String]] = Var(Vector.empty)

  def baseCredits: Signal[Vector[String]] = drawn.signal

  private val pictured: Var[Option[Pictured]] = Var(None)

  val picked: Var[Option[Pick]] = Var(None)

  val zooming: EventBus[Pick] = EventBus()

  val activating: EventBus[MapPoints] = EventBus()

  val playhead: Var[Option[Playback]] = Var(None)

  def picturing(picture: Picture): Unit = pictured.set(Some(Pictured.of(picture)))

  def element(entitlements: Signal[Entitlements]): HtmlElement =
    sectionTag(
      Classes.of(Class.Explore),
      child <-- entitlements
        .map(held => (held.allowed[Permission.InstanceRead], held.allowed[Permission.CatalogueRead]))
        .distinctBy(pair => (pair._1.isDefined, pair._2.isDefined))
        .map {
          case (Some(instance), Some(catalogue)) => asking(instance, catalogue, entitlements)
          case _ => p(Classes.of(Class.Status, Class.StatusFailed), "Reading the map is not permitted.")
        }
    )

  private def asking(
      instance: Allowed[Permission.InstanceRead],
      catalogue: Allowed[Permission.CatalogueRead],
      entitlements: Signal[Entitlements]
  ) =
    given Allowed[Permission.InstanceRead] = instance
    val config = Request.of(InstanceOperations, InstanceOperations.Config, transport)
    val status = Request.of(BasemapOperations, BasemapOperations.Status, transport)
    div(
      Classes.of(Class.ExploreBody),
      child <-- config.state
        .combineWith(status.state)
        .map((ui, basemap) => ui.shown.zip(basemap.shown).toRight(ExplorePage.waiting(ui, basemap)))
        .distinctBy(_.isRight)
        .map {
          case Right((ui, basemap)) =>
            ExplorePage
              .Shown(
                hash,
                transport,
                system,
                ui,
                basemap,
                entitlements,
                open,
                chrome,
                go,
                drawn.writer,
                pictured,
                picked,
                zooming.events,
                activating.events,
                playhead.signal
              )(using catalogue)
              .element
          case Left(line) => p(Classes.of(Class.Status), line)
        },
      onMountCallback(_ =>
        config.run(())
        status.run(())
      )
    )

object ExplorePage:
  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def foldId: String = "map-fold-body"

  def layersLine(on: Int): String = s"Layers · $on of ${PointLayers.total} on"

  def noFeatures: String = """{"type":"FeatureCollection","features":[]}"""

  def optionsId: String = "map-options"

  def baseHelp: String =
    "Readable and Physical are drawn from this server's own data (today's landscape); the online maps are OpenStreetMap's tiles"

  def motionNote: String = "Animations are off because your system asks for reduced motion."

  def pastNotice: String = "Today's terrain. Coastlines, rivers, lakes and vegetation were different in the past."

  def missingNotice(fetch: String): String =
    s"This map is not downloaded on this server. Run `$fetch` on the machine that runs it (a few hundred MB to a few GB), " +
      "then choose it again."

  def lackingNotice(missing: Vector[String], fetch: String): String =
    s"This map also draws ${missing.mkString(", ")}, which the download on this server left out. Run " +
      s"`$fetch --layer vector --keep-all` on the machine that runs it, then choose the map again."

  def baseOptionHint(base: BaseMap, local: BaseMap.Offline, fetch: String): String =
    if base.vector.isEmpty then "Tiles from the internet"
    else local.lacking.get(base).filter(_.nonEmpty).fold(pastNotice)(missing => lackingNotice(missing, fetch))

  def footNotice(asked: Option[BaseMap], local: BaseMap.Offline, fetch: String): Option[MapFoot.Notice] =
    val base = BaseMap.chosen(asked, local)
    if asked.exists(_.vector.isDefined) && local.downloaded == BaseMap.Downloaded.Absent then
      Some(MapFoot.Notice(missingNotice(fetch), MapFoot.Notice.Kind.Missing))
    else
      base.vector.map { _ =>
        local.lacking.get(base).filter(_.nonEmpty) match
          case Some(missing) => MapFoot.Notice(lackingNotice(missing, fetch), MapFoot.Notice.Kind.Lacking)
          case None          => MapFoot.Notice(pastNotice, MapFoot.Notice.Kind.Past)
      }

  def contoursWhy(base: BaseMap, relief: Boolean, fetch: String): Option[String] =
    if base != BaseMap.Physical then Some("Physical draws contours")
    else if !relief then Some(s"no relief downloaded — `$fetch --layer terrain`")
    else None

  def seaDepthWhy(base: BaseMap): Option[String] =
    Option.when(base.vector.isEmpty)("Readable and Physical draw the sea's depth")

  def waiting(ui: Loaded[UiConfig], basemap: Loaded[Basemap.Status]): String =
    (ui, basemap) match
      case (Loaded.Unreachable(_), _) | (_, Loaded.Unreachable(_)) => "The server does not answer."
      case (Loaded.Failed(error), _)                               => written(error.problems.head.text)
      case (_, Loaded.Failed(error))                               => written(error.problems.head.text)
      case (Loaded.Garbled, _) | (_, Loaded.Garbled)               => "The server's answer could not be read."
      case _                                                       => "Asking the server…"

  final case class Choice(
      base: BaseMap,
      names: MapPrefs.Shown,
      seaDepth: MapPrefs.Shown,
      contours: MapPrefs.Shown,
      language: MapPrefs.Language
  ) derives CanEqual

  object Choice:
    def of(prefs: MapPrefs, local: BaseMap.Offline): Choice =
      val base = BaseMap.chosen(prefs.base, local)
      Choice(
        base = base,
        names = prefs.names,
        seaDepth = base.vector.fold(MapPrefs.Shown.Hidden)(prefs.seaDepth),
        contours = if base == BaseMap.Physical then prefs.contours else MapPrefs.Shown.Hidden,
        language = prefs.language.getOrElse(MapPrefs.Language.local)
      )

  def start(prefs: MapPrefs, ui: UiConfig): Camera =
    prefs.camera.getOrElse(
      Camera(
        Position(Latitude.lift.carried(ui.mapStart.lat), Longitude.lift.carried(ui.mapStart.lon)),
        Zoom.lift.carried(ui.mapStart.zoom)
      )
    )

  def place(card: HTMLElement, shown: HoverCard): Unit =
    card.writeProperty(s"--${Token.CardX.name}", shown.x)
    card.writeProperty(s"--${Token.CardY.name}", shown.y)

  final class Shown(
      hash: HashState[UiState],
      transport: Fetcher,
      system: Signal[SystemMotion],
      ui: UiConfig,
      basemap: Basemap.Status,
      entitlements: Signal[Entitlements],
      open: WindowKey => Unit,
      chrome: MobileChrome,
      go: Route => Unit,
      credited: Observer[Vector[String]],
      pictured: Var[Option[Pictured]],
      picked: Var[Option[Pick]],
      zoomed: EventStream[Pick],
      activated: EventStream[MapPoints],
      playback: Signal[Option[Playback]]
  )(using Allowed[Permission.CatalogueRead]):
    private val surface: Var[Option[MapSurface]] = Var(None)
    private val hovered: Var[Option[HoverCard]] = Var(None)
    private val regionHovered: Var[Option[HoverCard]] = Var(None)
    private val carded: Signal[Option[HoverCard]] =
      hovered.signal.combineWith(regionHovered.signal).map(HoverCard.uppermost)
    private val regionsData: Var[Option[String]] = Var(None)
    private val geo = Request.of(PlacesOperations, PlacesOperations.Geo, transport)
    private val shown = Request.of(PlacesOperations, PlacesOperations.Show, transport)
    private val selectedPlace: Var[Option[Place.Id]] = Var(None)
    private val chosenPlaces: Signal[Vector[Place.Id]] =
      hash.current.map(state => Shown.gazetteers(state.filter)).distinct
    private val outlines: Var[Map[Place.Id, PlaceShape]] = Var(Map.empty)
    private val known: Var[Set[Place.Id]] = Var(Set.empty)
    private val unfitted: Var[Set[Place.Id]] = Var(Set.empty)
    private val motionNow: Var[SystemMotion] = Var(SystemMotion.Full)
    private val pickedShapes: Signal[Vector[PlaceShape]] =
      outlines.signal.combineWith(chosenPlaces).map((drawn, ids) => Shown.drawn(ids, drawn))
    private val chosenShape: Var[Option[PlaceShape]] = Var(None)
    private def regions: Regions = hash.now().filter.span(ui.time)
    private val period = hash.current.map(_.filter.span(ui.time)).distinctBy(span => (span.from, span.to))
    private val boundaries = hash.current.map(_.layers.overlaid(PointLayers.Overlay.Boundaries)).distinct
    private val points =
      PointPanel(
        hash,
        transport,
        surface,
        ui,
        entitlements,
        hovered,
        open,
        pictured,
        picked,
        zoomed,
        activated,
        playback
      )
    private val menu = MapMenu(hash, transport, surface, ui, hovered)
    private val style = BaseStyle(ui, basemap)
    private val local = style.local
    private val downloaded = style.downloaded
    private val configured = style.configured
    private val origin = style.origin
    private val choice: Signal[Choice] = hash.current.map(state => Choice.of(state.map, local)).distinct
    private val credits: Signal[Vector[String]] = surface.signal
      .flatMapSwitch(_.fold(EventStream.empty)(_.styles))
      .map(MapFoot.credits)
      .startWith(Vector.empty)
      .distinct
    private val foot = MapFoot(
      credits = credits,
      online = choice.map(_.base.online.isDefined).distinct,
      notice = hash.current
        .map(state => ExplorePage.footNotice(state.map.base, local, written(basemap.fetchCommand)))
        .distinct,
      docs = Shell.help(ui),
      go = go
    )
    private val deepest: Zoom = style.deepest

    def element: HtmlElement =
      div(
        Classes.of(Class.ExploreBody),
        chrome.holding(Drawer.MapTools, fold),
        div(
          Classes.of(Class.ExploreMap),
          div(
            Classes.of(Class.MapSurface),
            onMountUnmountCallbackWithState(
              mount = context =>
                val mounted = MapSurface.mount(context.thisNode.ref, start(hash.now().map, ui), deepest)
                mounted.counting(Regions.fill)
                if !mounted.viewport.bounds.collapsed then
                  hash.update(_.filtered(_.framed(Some(Filter.Box.of(mounted.viewport.bounds)))))
                surface.set(Some(mounted))
                mounted
              ,
              unmount = (_, mounted) =>
                surface.set(None)
                mounted.foreach(_.remove())
            )
          ),
          zoomControls,
          foot.element(surface.signal.flatMapSwitch(_.fold(EventStream.empty)(_.moved.mapTo(())))),
          credits --> credited,
          card,
          chosenPlace,
          placeChips,
          outlined,
          points.element,
          child <-- entitlements.map(menu.element)
        ),
        surface.signal.flatMapSwitch(_.fold(EventStream.empty)(_.clicked(Regions.fill))) --> { click =>
          click.features
            .flatMap(_.field("id").asText)
            .flatMap(text => summon[DomValue[Place.Id]].read(text).toOption)
            .headOption
            .foreach(id => selectedPlace.set(Some(id)))
        },
        selectedPlace.signal.combineWith(period) --> { (selected, span) =>
          selected.foreach(id => shown.run((id, Some(span.middle), None)))
        },
        shown.state
          .combineWith(selectedPlace.signal)
          .map((loaded, selected) => selected.flatMap(_ => loaded.shown.map(PlaceShape(_)))) --> chosenShape.writer,
        surface.signal.combineWith(chosenShape.signal, choice) --> { (held, place, _) =>
          held.foreach(mounted =>
            mounted.overlay(
              PlaceShape.source,
              place.fold(PlaceShape.none)(_.shape).toJs,
              PlaceShape.layers(MapColour.of(Token.Accent, mounted.container))
            )
          )
        },
        surface.signal.combineWith(choice) --> { (held, chosen) =>
          held.foreach(mounted => style.restyle(mounted, chosen))
        },
        surface.signal.combineWith(pickedShapes.map(PlaceShape.chosen), choice) --> { (held, shapes, _) =>
          held.foreach(mounted =>
            mounted.overlay(
              PlaceShape.picked,
              shapes.toJs,
              PlaceShape.pickLayers(MapColour.of(Token.Accent, mounted.container))
            )
          )
        },
        surface.signal.combineWith(choice, regionsData.signal, period, boundaries) --> {
          (held, chosen, data, _, shown) =>
            for
              mounted <- held
              json <- if shown then data else Some(ExplorePage.noFeatures)
            do overlay(mounted, chosen, json)
        },
        surface.signal.flatMapSwitch(
          _.fold(EventStream.empty)(mounted => mounted.moved.filter(_ => !mounted.viewport.bounds.collapsed))
        ) --> { camera =>
          hash.update(_.mapped(_.looking(camera)))
        },
        surface.signal.flatMapSwitch(
          _.fold(EventStream.empty)(mounted =>
            mounted.moved
              .settled(Delay.configured(ui.viewportDebounceMs))
              .map(_ => mounted.viewport.bounds)
              .filter(!_.collapsed)
              .map(Filter.Box.of)
          )
        ) --> (box => hash.update(_.filtered(_.framed(Some(box))))),
        surface.signal.combineWith(hash.current.map(_.map.camera).distinct, system) --> { (held, asked, motion) =>
          for
            mounted <- held
            camera <- asked
            if camera.written != mounted.camera.written
          do mounted.jump(camera, hash.now().map.motion.moves(motion))
        },
        surface.signal.flatMapSwitch(_.fold(EventStream.empty)(_.hovering(Regions.fill))) --> { hover =>
          regionHovered.set(hover.flatMap(HoverCard.of(_, regions)))
        },
        geo.state.map(_.shown.map(json => written(json))) --> regionsData.writer,
        period.combineWith(
          playback.map(_.map(_.window)).distinct,
          boundaries,
          hash.current.map(_.layers.states).distinct
        ) --> { (span, played, shown, states) =>
          if shown then
            played match
              case Some(window) => geo.run(window.asked(PointLayers.States.Mid))
              case None         => geo.run(span.asked(states))
        },
        playback.map(_.isDefined).distinct.changes --> { playing =>
          val on = hash.now().layers.overlaid(PointLayers.Overlay.Boundaries)
          if playing && !on then
            boundariesForPlayback.set(true)
            hash.update(_.layered(_.toggleOverlay(PointLayers.Overlay.Boundaries)))
          else if !playing && boundariesForPlayback.now() then
            boundariesForPlayback.set(false)
            if on then hash.update(_.layered(_.toggleOverlay(PointLayers.Overlay.Boundaries)))
        }
      )

    private val boundariesForPlayback: Var[Boolean] = Var(false)

    private def overlay(mounted: MapSurface, chosen: Choice, json: String): Unit =
      val ramp = Vector(Token.Ramp0, Token.Ramp1, Token.Ramp2, Token.Ramp3, Token.Ramp4)
        .map(token => MapColour.of(token, mounted.container))
      val (ink, halo) = chosen.base.tone(configured) match
        case MapTone.Light => (Token.MapLabelInkLight, Token.MapLabelHaloLight)
        case MapTone.Dark  => (Token.MapLabelInkDark, Token.MapLabelHaloDark)
      mounted.overlayJson(
        Regions.source,
        json,
        regions.layers(
          ramp,
          ink = MapColour.of(ink, mounted.container),
          halo = MapColour.of(halo, mounted.container)
        )
      )

    private def fitChosen(): Unit =
      val ids = Shown.gazetteers(hash.now().filter)
      val drawn = Shown.drawn(ids, outlines.now())
      if ids.forall(id => outlines.now().contains(id)) then
        unfitted.set(Set.empty)
        for
          mounted <- surface.now()
          wanted <- PlaceShape.around(drawn)
          if !PlaceShape.shows(view = mounted.viewport.bounds, wanted = wanted)
        do mounted.fit(wanted, Shown.fitPadding, Shown.fitDeepest, hash.now().map.motion.moves(motionNow.now()))

    private def outlined: HtmlElement =
      div(
        Classes.of(Class.IsHidden),
        system --> motionNow.writer,
        chosenPlaces --> { ids =>
          val added = ids.toSet -- known.now()
          known.set(ids.toSet)
          if added.nonEmpty then unfitted.update(_ ++ added)
        },
        children <-- chosenPlaces.split(identity) { (id, _, _) =>
          val read = Request.of(PlacesOperations, PlacesOperations.Show, transport)
          div(
            read.state --> {
              case Loaded.Ready(detail) =>
                outlines.update(_.updated(id, PlaceShape(detail)))
                if unfitted.now().contains(id) then fitChosen()
              case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
            },
            period --> (span => read.run((id, Some(span.middle), None))),
            onUnmountCallback(_ => outlines.update(_ - id))
          )
        }
      )

    private def placeChips: HtmlElement =
      div(
        Classes.of(Class.MapPlaceChips),
        Classes.when(chosenPlaces.map(_.isEmpty), Class.IsHidden),
        children <-- chosenPlaces.split(identity) { (id, _, _) =>
          span(
            Classes.of(Class.Chip),
            span(Classes.of(Class.Pfx), "place: "),
            PlacePicker.label(id, transport),
            button(
              typ := "button",
              Classes.of(Class.ChipX),
              aria.label := "Remove this place from the filter",
              "×",
              onClick --> (_ => hash.update(_.filtered(_.removing(Filter.Chip.Gazetteer(id)))))
            )
          )
        }
      )

    private def chosenPlace: HtmlElement =
      div(
        Classes.of(Class.MapPlace),
        Classes.when(chosenShape.signal.map(_.isEmpty), Class.IsHidden),
        role := "region",
        aria.label := "Chosen place",
        div(
          Classes.of(Class.Toolbar),
          div(Classes.of(Class.MapCardTitle), child.text <-- chosenShape.signal.map(_.fold("")(_.title))),
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "Close",
            onClick --> (_ => selectedPlace.set(None))
          )
        ),
        div(Classes.of(Class.MapCardNote), child.text <-- chosenShape.signal.map(_.fold("")(_.note))),
        ul(
          Classes.of(Class.MapFootprints),
          children <-- chosenShape.signal.map(_.fold(Vector.empty[String])(_.footprints).map(line => li(line)))
        )
      )

    private val previews: Var[Preview.Cache] = Var(Preview.Cache.empty(Preview.capacity(ui)))

    private def card: HtmlElement =
      val content = carded.map(_.map(shown => (shown.title, shown.note, shown.item))).distinct
      div(
        Classes.of(Class.MapCard),
        Classes.when(carded.map(_.isEmpty), Class.IsHidden),
        child <-- content.combineWith(previews.signal).map { (shown, kept) =>
          shown.fold(emptyNode) { (heading, note, item) =>
            item.flatMap(kept.get) match
              case Some(previewed) => Preview.view(previewed)
              case None            =>
                div(div(Classes.of(Class.MapCardTitle), heading), div(Classes.of(Class.MapCardNote), note))
          }
        },
        content.changes
          .collect { case Some((_, _, Some(item))) => item }
          .settled(Delay.configured(ui.debounce.previewMs))
          .withCurrentValueOf(entitlements) --> { (item, held) =>
          if !previews.now().holds(item) then
            Preview.fetch(transport, item, held)(found => previews.update(_.put(item, found)))
        },
        inContext(element => carded --> (shown => shown.foreach(place(element.ref, _))))
      )

    private def fold: HtmlElement =
      val open: Var[Boolean] = Var(false)
      val options: Var[Boolean] = Var(false)
      val layersOn = hash.current.map(_.layers.on).distinct
      div(
        Classes.of(Class.MapFold),
        Classes.when(open.signal, Class.IsOpen),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.MapFoldToggle),
          aria.controls := ExplorePage.foldId,
          aria.expanded <-- open.signal,
          Icon.Layers.element,
          span(child.text <-- layersOn.map(ExplorePage.layersLine)),
          onClick --> (_ => open.update(!_))
        ),
        div(
          Classes.of(Class.MapFoldBody),
          idAttr := ExplorePage.foldId,
          role := "dialog",
          aria.label := "Map layers",
          div(
            Classes.of(Class.LayersHead),
            h2(Classes.of(Class.LayersTitle), "Layers"),
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon),
              aria.label := "close the layers",
              "✕",
              onClick --> (_ => open.set(false))
            )
          ),
          points.toggles,
          div(
            Classes.of(Class.LayersBase),
            h3(Classes.of(Class.LayersSubtitle), "Background map"),
            baseControls(options),
            a(
              Classes.of(Class.LayersSettings),
              Route.followed(Route.Settings(SettingsSection.Data), go),
              "Map settings and downloads"
            )
          )
        ),
        inContext(box =>
          Seq(
            onKeyDown.filter(_.key == "Escape").compose(_.filter(_ => open.now())) --> { _ =>
              if options.now() then options.set(false)
              else
                open.set(false)
                Option(box.ref.querySelector(s".${Class.MapFoldToggle.name}")).foreach {
                  case toggle: HTMLElement => toggle.focus()
                  case _                   => ()
                }
            },
            documentEvents(_.onPointerDown) --> { event =>
              event.target match
                case target: Node if open.now() && !box.ref.contains(target) => open.set(false)
                case _                                                       => ()
            }
          )
        )
      )

    private def zoomControls: HtmlElement =
      val motion: Var[SystemMotion] = Var(SystemMotion.Full)
      val locked = menu.holding.map(_ == MapSurface.Hold.Locked)
      def zoomBy(levels: Double): Unit =
        surface.now().foreach { mounted =>
          val at = mounted.camera
          mounted.jump(
            Camera(at.centre, Zoom.level((at.zoom.inLevels + levels).max(0.0).min(deepest.inLevels))),
            hash.now().map.motion.moves(motion.now())
          )
        }
      div(
        Classes.of(Class.MapControls),
        system --> motion.writer,
        div(
          Classes.of(Class.MapZoom),
          role := "group",
          aria.label := "zoom",
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnIcon),
            aria.label := "Zoom in",
            title := "Zoom in",
            disabled <-- locked,
            "+",
            onClick --> (_ => zoomBy(1.0))
          ),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnIcon),
            aria.label := "Zoom out",
            title := "Zoom out",
            disabled <-- locked,
            "−",
            onClick --> (_ => zoomBy(-1.0))
          )
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnIcon, Class.MapActionsButton),
          aria.label := "Map actions",
          title := "Map actions",
          aria.hasPopup := true,
          Icon.More.element,
          onClick --> (_ => menu.actions())
        )
      )

    private def baseControls(open: Var[Boolean]): HtmlElement =
      div(
        Classes.of(Class.BtnGroup),
        role := "group",
        aria.label := "base map",
        select(
          Classes.of(Class.Field),
          aria.label := "base map",
          title := ExplorePage.baseHelp,
          local.offered.map(base =>
            option(
              value := base.wire,
              local.label(base),
              title := ExplorePage.baseOptionHint(base, local, written(basemap.fetchCommand)),
              selected <-- choice.map(_.base == base)
            )
          ),
          onChange.mapToValue --> (wire => BaseMap.read(wire).foreach(base => change(_.showingBase(base))))
        ),
        div(
          Classes.of(Class.MapOptionsAnchor),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnToggle, Class.BtnIcon),
            Classes.when(open.signal, Class.IsCurrent),
            aria.label := "map options",
            aria.hasPopup := true,
            aria.controls := ExplorePage.optionsId,
            aria.expanded <-- open.signal,
            title <-- choice.map(chosen =>
              if chosen.base.vector.isDefined then
                "Map options: names, their language, contours, the sea's depth; map motion"
              else "Map options: map motion"
            ),
            Icon.MapContours.element,
            onClick --> (_ => open.update(!_))
          ),
          mapOptions(open)
        )
      )

    private def mapOptions(open: Var[Boolean]): HtmlElement =
      val onVector = choice.map(_.base.vector.isDefined)
      val contoursWhy = choice.map(chosen =>
        ExplorePage.contoursWhy(
          chosen.base,
          StylePlan.terrain(downloaded, origin).isDefined,
          written(basemap.fetchCommand)
        )
      )
      val depthWhy = choice.map(chosen => ExplorePage.seaDepthWhy(chosen.base))
      div(
        Classes.of(Class.MapOptions),
        Classes.when(open.signal.map(!_), Class.IsHidden),
        idAttr := ExplorePage.optionsId,
        role := "dialog",
        aria.label := "map options",
        div(
          Classes.when(onVector.map(!_), Class.IsHidden),
          div(
            Classes.of(Class.MapOption),
            label(
              input(
                typ := "checkbox",
                controlled(
                  checked <-- choice.map(_.names == MapPrefs.Shown.Visible),
                  onClick.mapToChecked --> (on =>
                    change(_.showingNames(if on then MapPrefs.Shown.Visible else MapPrefs.Shown.Hidden))
                  )
                )
              ),
              span("Names")
            )
          ),
          div(
            Classes.of(Class.MapOption, Class.MapOptionRow),
            label(
              span("Language"),
              select(
                Classes.of(Class.Field),
                aria.label := "names' language",
                disabled <-- choice.map(_.names == MapPrefs.Shown.Hidden),
                MapPrefs.Language.offered.map((language, name) =>
                  option(value := language.wire, name, selected <-- choice.map(_.language == language))
                ),
                onChange.mapToValue --> (wire => change(_.speaking(MapPrefs.Language.read(wire))))
              )
            )
          ),
          div(
            Classes.of(Class.MapOption),
            Classes.when(contoursWhy.map(_.isDefined), Class.IsDisabled),
            label(
              input(
                typ := "checkbox",
                disabled <-- contoursWhy.map(_.isDefined),
                controlled(
                  checked <-- choice
                    .combineWith(contoursWhy)
                    .map((chosen, why) => why.isEmpty && chosen.contours == MapPrefs.Shown.Visible),
                  onClick.mapToChecked --> (on =>
                    change(_.showingContours(if on then MapPrefs.Shown.Visible else MapPrefs.Shown.Hidden))
                  )
                )
              ),
              span("Contour lines")
            ),
            child <-- contoursWhy.map(_.fold(emptyNode)(why => div(Classes.of(Class.MapOptionWhy), why)))
          ),
          div(
            Classes.of(Class.MapOption),
            Classes.when(depthWhy.map(_.isDefined), Class.IsDisabled),
            label(
              input(
                typ := "checkbox",
                disabled <-- depthWhy.map(_.isDefined),
                controlled(
                  checked <-- choice
                    .combineWith(depthWhy)
                    .map((chosen, why) => why.isEmpty && chosen.seaDepth == MapPrefs.Shown.Visible),
                  onClick.mapToChecked --> (on =>
                    change(prefs =>
                      Choice
                        .of(prefs, local)
                        .base
                        .vector
                        .fold(prefs)(style =>
                          prefs.showingSeaDepth(style, if on then MapPrefs.Shown.Visible else MapPrefs.Shown.Hidden)
                        )
                    )
                  )
                )
              ),
              span("Sea depth")
            ),
            child <-- depthWhy.map(_.fold(emptyNode)(why => div(Classes.of(Class.MapOptionWhy), why)))
          )
        ),
        div(
          Classes.of(Class.MapOption),
          Classes.when(onVector, Class.IsHidden),
          div(
            Classes.of(Class.MapOptionWhy),
            "Names, contours and the sea's depth are options of Readable and Physical."
          )
        ),
        div(
          Classes.of(Class.MapOption, Class.MapOptionRow),
          label(
            span("Map motion"),
            select(
              Classes.of(Class.Field),
              aria.label := "map motion",
              MapMotion.values.toVector.map(motion =>
                option(value := motion.wire, motion.label, selected <-- hash.current.map(_.map.motion == motion))
              ),
              onChange.mapToValue --> (wire => MapMotion.read(wire).foreach(motion => change(_.moving(motion))))
            )
          ),
          child <-- hash.current
            .map(_.map.motion)
            .combineWith(system)
            .map((motion, held) => motion.heldBySystem(held))
            .distinct
            .map(held =>
              if held then div(Classes.of(Class.MapOptionWhy), role := "note", ExplorePage.motionNote) else emptyNode
            )
        ),
        div(
          Classes.of(Class.MapOptionRow, Class.MapOptionsActions),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
            "Reset",
            disabled <-- hash.current.map(_.map.optionsDefault),
            onClick --> (_ => change(_.optionsReset))
          ),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
            "Close",
            onClick --> (_ => open.set(false))
          )
        )
      )

    private def change(update: MapPrefs => MapPrefs): Unit = hash.update(_.mapped(update))

  object Shown:
    def gazetteers(filter: Filter): Vector[Place.Id] = filter.chips.flatMap {
      case Filter.Chip.Gazetteer(id) => Some(id)
      case Filter.Chip.Tag(_) | Filter.Chip.Author(_) | Filter.Chip.Place(_) | Filter.Chip.Topic(_) |
          Filter.Chip.Status(_) | Filter.Chip.Goal(_) =>
        None
    }

    def drawn(ids: Vector[Place.Id], shapes: Map[Place.Id, PlaceShape]): Vector[PlaceShape] = ids.flatMap(shapes.get)

    def fitPadding: Viewport.Pixels = Viewport.Pixels.of(20)

    def fitDeepest: Zoom = Zoom.level(9)
