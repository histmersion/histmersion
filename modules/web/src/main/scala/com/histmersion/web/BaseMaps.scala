package com.histmersion
package web

import hearth.kindlings.optics.syntax.*

import com.raquo.laminar.api.L.*
import com.histmersion.api.BBox
import com.histmersion.web.map.*
import com.histmersion.web.ui.Layout
import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.basemap.{Basemap, BaseMapSource, BaseStyles}
import com.histmersion.api.instance.UiConfig
import com.histmersion.web.map.MapSurface
import com.histmersion.api.Html
import com.histmersion.api.Html.html as markup
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Helper, "pending G63 (no free-standing helper objects)")
object BaseMaps:
  val status: Var[Option[Basemap.Status]] = Var(None)

  val localOnly: Var[Boolean] = Var(false)

  val shown: Var[BaseMap] = Var(BaseMap.Standard)

  val software: Var[Boolean] = Var(false)

  val view: Var[Option[(Double, GeoBounds)]] = Var(None)

  def defaultLocal(s: Option[Basemap.Status]): BaseMap =
    if s.exists(st => st.available.available && st.missing(BaseStyles.Readable.id).isEmpty) || s.isEmpty then
      BaseMap.Readable
    else BaseMap.Physical

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def effective(b: BaseMap, local: Boolean, s: Option[Basemap.Status]): BaseMap =
    if local && b.online then defaultLocal(s) else b

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def choices(local: Boolean): List[BaseMap] = if local then BaseMap.vectors else BaseMap.values.toList

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def optionLabel(b: BaseMap, s: Option[Basemap.Status]): String =
    if b.online then b.label.value
    else if !s.forall(_.available.available) then shown"${b.label} — not downloaded"
    else if s.exists(st => st.missing(Basemap.StyleState.Id(b.wire.value)).nonEmpty) then
      shown"${b.label} — needs the full download"
    else b.label.value

  val PastNotice: String =
    "Today's terrain. Coastlines, rivers, lakes and vegetation were different in the past."

  val SoftwareNotice: String =
    "This browser draws maps without a GPU: the relief is left out to keep the map quick."

  val BaseMapPage: String = "exploring/web-ui.md#the-base-map"

  val OfflinePage = "how-to/offline.md#the-one-time-download"

  def missingNotice(s: Option[Basemap.Status]): String =
    val cmd = s.map(_.fetchCommand).getOrElse(Basemap.FetchCommand)
    s"This map is not downloaded on this server. Run `$cmd` on the machine that runs it (a few hundred MB to a few GB), " +
      "then choose it again."

  def lackingNotice(missing: List[String]): String =
    s"This map also draws ${missing.mkString(", ")}, which the download on this server left out. Run " +
      s"`${Basemap.KeepAllCommand}` on the machine that runs it, then choose the map again."

  val allCreditsLink: Html =
    markup"""<a class="map-credits-all" href="${Route.Settings(SettingsSection.Credits).path}">Data sources</a>"""

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def creditsHtml(credits: Seq[BaseMapSpec.Raster.Attribution]): Html =
    Html.join(credits.map(_.value.trim).filter(_.nonEmpty).distinct.map(Html.sanitize), markup" · ")

  def noticeLift(
      noticeLeft: Double,
      noticeRight: Double,
      creditsLeft: Double,
      creditsRight: Double,
      creditsHeight: Double,
      room: Double = Double.MaxValue
  ): Double =
    val lift = if noticeRight > creditsLeft && creditsRight > noticeLeft then creditsHeight + 4 else 0
    if lift > room then 0.0 else lift

  val Languages: List[(String, String)] = List(
    "en" -> "English",
    "local" -> "Local (own script)",
    "de" -> "Deutsch",
    "fr" -> "Français",
    "it" -> "Italiano",
    "es" -> "Español",
    "el" -> "Ελληνικά",
    "tr" -> "Türkçe",
    "ru" -> "Русский",
    "ar" -> "العربية",
    "he" -> "עברית",
    "fa" -> "فارسی",
    "zh-Hans" -> "中文"
  )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def raster(b: BaseMap, ui: UiConfig): BaseMapSpec.Raster =
    val osm = "© <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a> contributors (ODbL)"
    val url = b.url.map(_.value).getOrElse(ui.tiles.value)
    val credit =
      if url.contains("openstreetmap.fr/hot") then s"$osm · tiles © Humanitarian OSM Team, OSM France" else osm
    BaseMapSpec.Raster(
      BaseMapSpec.Raster.Template(url),
      BaseMapSpec.Raster.MaxZoom(ui.tilesMaxZoom.value),
      BaseMapSpec.Raster.Attribution(credit),
      dark = (if BaseMap.darkened(b, MapTone.parse(MapTone.Wire(ui.tilesTone.value))) then BaseMapSpec.Raster.Dark.Dark
              else BaseMapSpec.Raster.Dark.Light)
    )

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def plan(
      b: BaseMap,
      s: Option[Basemap.Status],
      prefs: MapPrefs,
      ui: UiConfig,
      local: Boolean,
      soft: Boolean
  ): (BaseMapSpec, Option[(String, Boolean)], Basemap.Zoom) =
    b.vector match
      case None    => (raster(b, ui), None, Basemap.Zoom(ui.tilesMaxZoom.value))
      case Some(v) =>
        s.filter(_.available.available) match
          case Some(st) =>
            val lang = prefs.language.map(_.value).getOrElse(ui.mapLanguage.value)
            val spec = BaseMapSpec.Vector(
              v,
              st,
              BaseMapSpec.Vector.Lang(lang),
              (if prefs.names.map(_.shown).getOrElse(true) then BaseMapSpec.Vector.Names.Shown
               else BaseMapSpec.Vector.Names.Hidden),
              (if prefs.contours.map(_.shown).getOrElse(true) then BaseMapSpec.Vector.Contours.Shown
               else BaseMapSpec.Vector.Contours.Hidden),
              (if prefs.seaDepth(v) then BaseMapSpec.Vector.SeaDepth.Shown else BaseMapSpec.Vector.SeaDepth.Hidden),
              reduced = (if soft then BaseMapSpec.Vector.Reduced.Reduced else BaseMapSpec.Vector.Reduced.Full)
            )
            val lacking = st.missing(Basemap.StyleState.Id(b.wire.value))
            val notice = if lacking.nonEmpty then (lackingNotice(lacking.map(_.value)), true) else (PastNotice, false)
            (spec, Some(notice), Basemap.Zoom(st.mapMaxZoom.value))
          case None =>
            (
              if local then BaseMapSpec.Blank else raster(BaseMap.Standard, ui),
              Some((missingNotice(s), true)),
              Basemap.Zoom(if local then ui.tilesMaxZoom.value else ui.tilesMaxZoom.value)
            )

  var current: BaseMapSpec = BaseMapSpec.Blank

  private var ui: UiConfig = null
  private var surface: MapSurface = null
  private var noticeEl: Option[dom.HTMLElement] = None

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def configure(config: UiConfig): Unit =
    ui = config
    localOnly.set(config.baseMapSource.value == BaseMapSource.Local)

  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  def refresh(): Unit =
    ApiClient
      .basemap()
      .foreach(s => status.set(Some(s)))(using scala.scalajs.concurrent.JSExecutionContext.Implicits.queue)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def install(m: MapSurface, config: UiConfig)(using Owner): Unit =
    surface = m
    ui = config
    software.set(m.capabilities.software.software)
    view.set(Some((m.zoom.value, m.bounds)))
    val _ = m.on(MapEventKind.MoveEnd)(_ => view.set(Some((m.zoom.value, m.bounds))))
    val _ = m.on(MapEventKind.MoveStart)(e => if e.native.isDefined && !moved then { moved = true; foldAfterMove() })
    val _ = m.on(MapEventKind.BaseMapReady)(_ => if m.credits != drawnCredits then drawFoot())
    refresh()
    status.signal.foreach { s =>
      if localOnly.now() && !UiState.stored(UiState.baseMap) && UiState.baseMap.now().online then
        UiState.set(UiState.baseMap := defaultLocal(s))()
    }
    UiState.baseMap.signal.combineWith(status.signal, UiState.mapOptions.signal).foreach { (b, s, prefs) =>
      val eb = effective(b, localOnly.now(), s)
      shown.set(eb)
      val (spec, notice, maxZoom) = plan(eb, s, prefs, config, localOnly.now(), software.now())
      m.setMaxZoom(MapSurface.MaxZoom(maxZoom.value.toDouble))
      m.setBaseMap(spec)
      current = spec
      setNotice(
        notice.map((t, warn) => (if software.now() && eb.vector.isDefined then s"$t $SoftwareNotice" else t, warn)),
        lacking = notice.exists(_._1.startsWith("This map also"))
      )
      m.container.classList.toggle("basemap-vector", eb.vector.isDefined && spec.isInstanceOf[BaseMapSpec.Vector])
    }

  private def setNotice(n: Option[(String, Boolean)], lacking: Boolean): Unit =
    notice = n.map((t, w) => (t, w, lacking))
    drawFoot()

  private var notice: Option[(String, Boolean, Boolean)] = None
  private var drawnCredits: Seq[BaseMapSpec.Raster.Attribution] = Nil
  private var footOpen: Option[Boolean] = None
  private var moved = false
  private var noticeLifted = 0.0

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def footOpenNow(chosen: Option[Boolean], moved: Boolean, warns: Boolean): Boolean = chosen.getOrElse(warns || !moved)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def keepsOsmCredit(b: BaseMap): Boolean = b.online

  private def foldAfterMove(): Unit =
    noticeEl.foreach { box =>
      if footOpen.isEmpty && !notice.exists(_._2) then
        MapFold.set(box, MapFold.Open.Folded)
        dom.window.requestAnimationFrame((_: Double) => fitNotice())
    }

  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def drawFoot(): Unit =
    noticeEl.foreach(_.remove())
    noticeEl = None
    val credits = surface.credits
    drawnCredits = credits
    if notice.nonEmpty || credits.nonEmpty then
      val box = dom.document.createElement("div").asInstanceOf[dom.HTMLElement]
      box.className = if notice.exists(_._2) then "map-foot is-missing hd-map-control" else "map-foot hd-map-control"
      val open = footOpenNow(footOpen, moved, notice.exists(_._2))
      HtmlSink.replace(
        box,
        MapFold.toggleHtml(
          MapFold.ClassName("btn--icon map-foot-toggle"),
          MapFold.ControlsId("map-foot-body"),
          if notice.nonEmpty then MapFold.Label("about this map: its terrain and credits")
          else MapFold.Label("map credits"),
          Icon.html(Icon.Info),
          (if open then MapFold.Open.Open else MapFold.Open.Folded)
        )
      )
      MapFold.set(box, (if open then MapFold.Open.Open else MapFold.Open.Folded))
      box.classList.toggle("is-expanded", footOpen.contains(true))
      if keepsOsmCredit(shown.now()) then
        val osm = dom.document.createElement("span").asInstanceOf[dom.HTMLElement]
        osm.className = "map-credits-keep"
        HtmlSink.replace(osm, markup"""© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>""")
        box.appendChild(osm)
      MapFold.wire(
        box,
        o => { footOpen = Some(o.changed); box.classList.toggle("is-expanded", o.changed); fitNotice() }
      )
      val body = dom.document.createElement("div").asInstanceOf[dom.HTMLElement]
      body.className = "map-foot-body"
      body.id = "map-foot-body"
      box.appendChild(body)
      notice.foreach { (text, warn, lacking) =>
        val el = dom.document.createElement("div").asInstanceOf[dom.HTMLElement]
        el.className = "terrain-notice"
        el.setAttribute("role", "note")
        val p = dom.document.createElement("span")
        p.textContent = text
        val a = dom.document.createElement("a").asInstanceOf[dom.HTMLAnchorElement]
        a.href = if lacking then ui.docsUrl.page(OfflinePage)
        else if warn then ui.docsUrl.page("how-to/offline.md")
        else ui.docsUrl.page(BaseMapPage)
        a.target = "_blank"
        a.rel = "noopener"
        a.textContent = if warn then "How to download it" else "Why?"
        el.appendChild(p)
        el.appendChild(dom.document.createTextNode(" "))
        el.appendChild(a)
        body.appendChild(el)
      }
      if credits.nonEmpty then
        val c = dom.document.createElement("div").asInstanceOf[dom.HTMLElement]
        c.className = "map-credits"
        HtmlSink.replace(c, markup"${creditsHtml(credits)} · $allCreditsLink")
        Option(c.querySelector(".map-credits-all")).foreach(
          _.addEventListener(
            "click",
            (e: dom.MouseEvent) =>
              if Router.plain(e) then { e.preventDefault(); Router.go(Route.Settings(SettingsSection.Credits)) }
          )
        )
        body.appendChild(c)
      surface.corner(Corner.BottomLeft).appendChild(box)
      noticeEl = Some(box)
      cornerWatch.foreach(_.observe(box))
      dom.window.requestAnimationFrame((_: Double) => fitNotice())
    else
      noticeLifted = 0.0
      surface.container.style.setProperty("--terrain-notice-lift", "0px")

  private lazy val cornerWatch: Option[scala.scalajs.js.Dynamic] =
    val ro = scala.scalajs.js.Dynamic.global.ResizeObserver
    Option.when(!scala.scalajs.js.isUndefined(ro)) {
      val o = scala.scalajs.js.Dynamic.newInstance(ro)(
        ((_: scala.scalajs.js.Any) => fitNotice()): scala.scalajs.js.Function1[scala.scalajs.js.Any, Unit]
      )
      o.observe(surface.corner(Corner.BottomRight))
      o.observe(surface.container)
      o
    }

  private def fitNotice(): Unit =
    val _ = cornerWatch
    noticeEl.foreach { n =>
      val boxes = surface
        .corner(Corner.BottomRight)
        .children
        .toList
        .map(_.getBoundingClientRect())
        .filter(r => r.width > 0 && r.height > 0)
      val nr = n.getBoundingClientRect()
      val above = surface
        .corner(Corner.TopLeft)
        .children
        .toList
        .map(_.getBoundingClientRect())
        .filter(r => r.width > 0 && r.height > 0)
        .map(_.bottom)
        .maxOption
        .getOrElse(surface.container.getBoundingClientRect().top)
      val room = nr.top + noticeLifted - above - 4
      val lift = if boxes.isEmpty then 0.0
      else
        noticeLift(
          nr.left,
          nr.right,
          boxes.map(_.left).min,
          boxes.map(_.right).max,
          boxes.map(_.bottom).max - boxes.map(_.top).min,
          room
        )
      noticeLifted = lift
      surface.container.style.setProperty("--terrain-notice-lift", s"${lift}px")
    }

  private val open: Var[Boolean] = Var(false)

  private val onVector: Signal[Boolean] = shown.signal.map(_.vector.isDefined)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def baseSelect: HtmlElement =
    select(
      cls := "field map-base-select",
      aria.label := "base map",
      title := "Readable and Physical are drawn from this server's own data (today's landscape); the online maps are OpenStreetMap's tiles",
      children <-- localOnly.signal
        .combineWith(status.signal)
        .map((l, s) =>
          choices(l).map(b =>
            option(
              value := b.wire.value,
              optionLabel(b, s),
              title := (if b.online then "Tiles from the internet"
                        else
                          s.map(_.missing(Basemap.StyleState.Id(b.wire.value)).map(_.value))
                            .filter(_.nonEmpty)
                            .fold(PastNotice)(lackingNotice))
            )
          )
        ),
      controlled(
        value <-- shown.signal.map(_.wire.value).composeChanges(_.delay(0)),
        onChange.mapToValue --> { v =>
          BaseMap.fromWire(BaseMap.Wire(v)).foreach { b =>
            if b.vector.isDefined then refresh()
            UiState.set(UiState.baseMap := b)()
          }
        }
      )
    )

  private def optionsButton: HtmlElement =
    button(
      typ := "button",
      idAttr := "map-options-button",
      cls := "btn btn--toggle btn--icon map-options-btn",
      aria.label := "map options",
      htmlAttr("aria-haspopup", com.raquo.laminar.codecs.StringAsIsCodec) := "dialog",
      aria.controls := "map-options",
      aria.expanded <-- open.signal,
      title <-- onVector.map(b =>
        if b then "Map options: names, their language, contours, the sea's depth; map motion"
        else "Map options: map motion"
      ),
      Icon(Icon.MapContours),
      onClick --> { _ => open.update(!_) }
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def defaultLanguage: String =
    if ui == null || ui.mapLanguage.value.isEmpty then "en" else ui.mapLanguage.value

  def languageChoices(default: String): List[(String, String)] =
    if Languages.exists(_._1 == default) then Languages else Languages :+ (default -> default)

  private def label_(mods: Modifier[HtmlElement]*): HtmlElement = htmlTag("label")(mods*)

  private def setPrefs(f: MapPrefs => MapPrefs): Unit = UiState.set(UiState.mapOptions := f(UiState.mapOptions.now()))()

  private def relief(s: Option[Basemap.Status]): Option[Basemap.LayerInfo] =
    s.flatMap(_.layers.find(l => l.layer == Basemap.Layer.Terrain.wire && l.present.present && l.error.isEmpty))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def deeperRelief(i: Basemap.LayerInfo): Boolean = i.focus.nonEmpty || i.onDemand.exists(_.enabled.enabled)

  val ContoursFromZoom: Double = 11.0

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def contoursWhy(b: BaseMap, s: Option[Basemap.Status], soft: Boolean): Option[String] =
    if b != BaseMap.Physical then Some("Physical draws contours")
    else if soft then Some("not drawn without a GPU")
    else
      relief(s) match
        case None                        => Some(s"no relief downloaded — `${Basemap.FetchCommand} --layer terrain`")
        case Some(i) if !deeperRelief(i) =>
          Some(
            s"no detailed relief: no focus region downloaded and on-demand relief is off — " +
              s"`${Basemap.FetchCommand} --layer terrain --focus <region>`"
          )
        case _ => None

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def meets(v: GeoBounds, b: BBox): Boolean =
    v.south.value <= b.maxLat.value && v.north.value >= b.minLat.value && v.west.value <= b.maxLon.value && v.east.value >= b.minLon.value

  def contoursNote(s: Option[Basemap.Status], z: Double, v: GeoBounds): Option[String] =
    relief(s).flatMap { i =>
      val inFocus = i.focus.exists(f => BBox.parse(f.bbox).exists(meets(v, _)))
      if z < ContoursFromZoom then Some(f"zoom in to see contours (from zoom ${ContoursFromZoom.toInt}%d)")
      else if !inFocus && !i.onDemand.exists(_.enabled.enabled) then
        Some(
          s"outside the detailed relief (${i.focus.map(_.name).mkString(", ")}) and on-demand relief is off: " +
            "contours here follow the coarse relief"
        )
      else None
    }

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def seaDepthWhy(b: BaseMap, s: Option[Basemap.Status], soft: Boolean): Option[String] =
    if b.vector.isEmpty then Some("Readable and Physical draw the sea's depth")
    else if soft then Some("not drawn without a GPU")
    else if !s.exists(
        _.layers.exists(l => l.layer == Basemap.Layer.Bathymetry.wire && l.present.present && l.error.isEmpty)
      )
    then Some(s"no sea floor downloaded — `${Basemap.FetchCommand} --layer bathymetry`")
    else None

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def panel: HtmlElement =
    val why = shown.signal.combineWith(status.signal, software.signal).map(contoursWhy.tupled)
    val note = why.combineWith(status.signal, view.signal).map { (w, s, v) =>
      if w.isDefined then None else v.flatMap((z, b) => contoursNote(s, z, b))
    }
    val depthWhy = shown.signal.combineWith(status.signal, software.signal).map(seaDepthWhy.tupled)
    div(
      idAttr := "map-options",
      cls := "map-options",
      role := "dialog",
      aria.label := "map options",
      cls("is-hidden") <-- open.signal.map(!_),
      div(
        cls := "map-options-vector",
        cls("is-hidden") <-- onVector.map(!_),
        div(
          cls := "map-option",
          label_(
            input(
              typ := "checkbox",
              cls := "map-option-names",
              checked <-- UiState.mapOptions.signal.map(_.names.map(_.shown).getOrElse(true)),
              onInput.mapToChecked --> (on =>
                setPrefs(_.modify(_.names).setTo(Option.when(!on)(MapPrefs.Names.Hidden)))
              )
            ),
            span("Names")
          )
        ),
        div(
          cls := "map-option map-option-row",
          label_(
            span("Language"),
            select(
              cls := "field map-language-select",
              aria.label := "names' language",
              disabled <-- UiState.mapOptions.signal.map(_.names.exists(!_.shown)),
              languageChoices(defaultLanguage).map((code, name) => option(value := code, name)),
              controlled(
                value <-- UiState.mapOptions.signal.map(_.language.map(_.value).getOrElse(defaultLanguage)),
                onChange.mapToValue --> (v =>
                  setPrefs(_.modify(_.language).setTo(Option.when(v != defaultLanguage)(MapPrefs.Language(v))))
                )
              )
            )
          )
        ),
        div(
          cls := "map-option",
          cls("is-disabled") <-- why.map(_.isDefined),
          label_(
            input(
              typ := "checkbox",
              cls := "map-option-contours",
              disabled <-- why.map(_.isDefined),
              checked <-- UiState.mapOptions.signal
                .combineWith(why)
                .map((p, w) => w.isEmpty && p.contours.map(_.shown).getOrElse(true)),
              onInput.mapToChecked --> (on =>
                setPrefs(_.modify(_.contours).setTo(Option.when(!on)(MapPrefs.Contours.Hidden)))
              )
            ),
            span("Contour lines")
          ),
          child.maybe <-- why
            .combineWith(note)
            .map((w, n) => w.orElse(n).map(t => div(cls := "map-option-why map-option-contours-why", t)))
        ),
        div(
          cls := "map-option",
          cls("is-disabled") <-- depthWhy.map(_.isDefined),
          label_(
            input(
              typ := "checkbox",
              cls := "map-option-depth",
              disabled <-- depthWhy.map(_.isDefined),
              checked <-- UiState.mapOptions.signal
                .combineWith(shown.signal, depthWhy)
                .map((p, b, w) => w.isEmpty && b.vector.exists(p.seaDepth)),
              onInput.mapToChecked --> (on =>
                shown
                  .now()
                  .vector
                  .foreach(v =>
                    setPrefs(_.withSeaDepth(v, (if on then MapPrefs.SeaDepth.Shown else MapPrefs.SeaDepth.Hidden)))
                  )
              )
            ),
            span("Sea depth")
          ),
          child.maybe <-- depthWhy.map(_.map(w => div(cls := "map-option-why map-option-depth-why", w)))
        )
      ),
      div(
        cls := "map-option map-options-online",
        cls("is-hidden") <-- onVector,
        div(cls := "map-option-why", "Names, contours and the sea's depth are options of Readable and Physical.")
      ),
      motionOption,
      div(
        cls := "map-option map-option-row",
        button(
          typ := "button",
          cls := "btn btn--ghost btn--sm map-options-reset",
          "Reset",
          disabled <-- UiState.mapOptions.signal.map(_ == MapPrefs()),
          onClick --> { _ =>
            Option(dom.document.querySelector(".map-options-close")).foreach(_.asInstanceOf[dom.HTMLElement].focus())
            setPrefs(_ => MapPrefs())
          }
        ),
        button(
          typ := "button",
          cls := "btn btn--ghost btn--sm map-options-close",
          "Close",
          onClick --> { _ => close() }
        )
      )
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def motionOption: HtmlElement =
    div(
      cls := "map-option map-option-row map-option-motion",
      label_(
        span("Map motion"),
        select(
          cls := "field map-motion-select",
          idAttr := "map-motion-select",
          aria.label := "map motion",
          aria.describedBy <-- MotionPref.heldBySystem.map(h => if h.held then "map-motion-note" else ""),
          MapMotion.values.toList.map(m => option(value := m.wire.value, m.label)),
          controlled(
            value <-- UiState.mapMotion.signal.map(_.wire.value),
            onChange.mapToValue --> (v =>
              MapMotion.fromWire(MapMotion.Wire(v)).foreach(m => UiState.set(UiState.mapMotion := m)())
            )
          )
        )
      ),
      child.maybe <-- MotionPref.heldBySystem.map(h =>
        Option.when(h.held)(
          div(idAttr := "map-motion-note", cls := "map-option-why map-motion-note", role := "note", MotionNote)
        )
      )
    )

  val MotionNote = "Animations are off because your system asks for reduced motion."

  private def firstControl(): Option[dom.HTMLElement] =
    dom.document
      .querySelectorAll("#map-options input, #map-options select")
      .toList
      .map(_.asInstanceOf[dom.HTMLElement])
      .find(e => e.offsetParent != null && !e.asInstanceOf[js.Dynamic].disabled.asInstanceOf[Boolean])

  def placement(
      buttonLeft: Double,
      buttonRight: Double,
      buttonBottom: Double,
      width: Double,
      windowWidth: Double
  ): (Double, Double) =
    val x = math.max(8.0, math.min(windowWidth - width - 8, buttonRight - width))
    (if buttonLeft < 0 then 8.0 else x, buttonBottom + 4)

  enum PanelSide:
    case Below(top: Double)
    case Above(bottom: Double)

  def panelSide(buttonTop: Double, buttonBottom: Double, windowHeight: Double, minBelow: Double): PanelSide =
    val below = windowHeight - buttonBottom - 4
    if below < minBelow && buttonTop - 4 > below then PanelSide.Above(windowHeight - buttonTop + 4)
    else PanelSide.Below(buttonBottom + 4)

  private def place(): Unit =
    for
      b <- Option(dom.document.getElementById("map-options-button"))
      p <- Option(dom.document.getElementById("map-options")).map(_.asInstanceOf[dom.HTMLElement])
    do
      val r = b.getBoundingClientRect()
      val (x, y) =
        placement(r.left, r.right, r.bottom, math.min(300.0, dom.window.innerWidth * 0.92), dom.window.innerWidth)
      p.style.setProperty("--map-options-x", s"${x}px")
      p.style.setProperty("--map-options-y", s"${y}px")
      val minBelow = if Viewport.tabletNow then Layout.mapOptionsMinBelow.value.toDouble else 0.0
      panelSide(r.top, r.bottom, dom.window.innerHeight, minBelow) match
        case PanelSide.Above(bottom) =>
          p.classList.add("is-above")
          p.style.setProperty("--map-options-b", s"${bottom}px")
        case PanelSide.Below(_) => p.classList.remove("is-above")

  private def close(): Unit =
    open.set(false)
    Option(dom.document.getElementById("map-options-button")).foreach(_.asInstanceOf[dom.HTMLElement].focus())

  def controls: HtmlElement =
    div(
      cls := "btn-group map-base-group",
      role := "group",
      aria.label := "base map",
      baseSelect,
      div(cls := "map-options-anchor", optionsButton, panel),
      documentEvents(_.onKeyDown) --> { e => if e.key == "Escape" && open.now() then close() },
      documentEvents(_.onPointerDown) --> { e =>
        val t = e.target.asInstanceOf[dom.Element]
        if open.now() && t != null && t.closest(".map-options-anchor") == null then open.set(false)
      },
      open.signal.changes.filter(identity) --> { _ =>
        place()
        dom.window.setTimeout(() => firstControl().foreach(_.focus()), 0)
      },
      windowEvents(_.onResize) --> { _ => if open.now() then place() }
    )
