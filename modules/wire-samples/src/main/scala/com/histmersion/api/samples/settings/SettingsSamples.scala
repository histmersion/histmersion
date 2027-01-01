package com.histmersion
package api.samples.settings

import api.kernel.BuildId
import api.kernel.time.Year
import api.samples.WireSample
import api.settings.{Field, Page, Written}
import api.settings.instance.{Info, Session, UiConfig}

import hearth.kindlings.optics.syntax.*

object SettingsSamples:
  def uiConfig: UiConfig =
    UiConfig(
      tiles = UiConfig.Tiles("/blank/{z}/{x}/{y}"),
      tilesMaxZoom = UiConfig.Zoom(14),
      markerRadius = UiConfig.Pixels(8),
      viewportDebounceMs = UiConfig.Millis(100),
      pageSize = UiConfig.Rows(50),
      facetSuggestions = UiConfig.Rows(20),
      placeSearchLetters = UiConfig.Letters(3),
      treeDepth = UiConfig.Depth(2),
      treeSamples = UiConfig.Rows(3),
      maxBuckets = UiConfig.Limit(100),
      debounce = UiConfig.Debounce(
        suggestMs = UiConfig.Millis(100),
        searchMs = UiConfig.Millis(100),
        reloadMs = UiConfig.Millis(100),
        previewMs = UiConfig.Millis(100)
      ),
      time = UiConfig.Time(min = Year(-1000L), max = Year(1000L), defaultFrom = Year(-100L), defaultTo = Year(100L)),
      published = UiConfig.Published(min = Year(100L), max = Year(1000L)),
      narrowMaxWidthPx = UiConfig.Pixels(600),
      narrowMaxHeightPx = UiConfig.Pixels(500),
      tabletMaxWidthPx = UiConfig.Pixels(900),
      events = UiConfig.Events(
        localFadeSeconds = UiConfig.Interval(1.0),
        regionalFadeSeconds = UiConfig.Interval(2.0),
        mapLimit = UiConfig.Limit(100),
        outlineToleranceDeg = UiConfig.Degrees(0.1)
      ),
      mapTiles = UiConfig.MapTiles(maxZoom = UiConfig.Zoom(14), playbackBucketSeconds = UiConfig.Interval(1.0)),
      countersPollSeconds = UiConfig.Seconds(30),
      jobPollMs = UiConfig.Millis(1000),
      keyRequired = UiConfig.KeyRequired(literal = false),
      tilesTone = UiConfig.Tone("light"),
      tilesMuted = UiConfig.Tiles("/blank/{z}/{x}/{y}"),
      docsUrl = UiConfig.Docs("/docs/"),
      doiResolver = UiConfig.DoiResolver("/doi/"),
      mapStart = UiConfig.MapStart(
        mode = UiConfig.MapStart.Mode("fixed"),
        lat = UiConfig.Degrees(40.0),
        lon = UiConfig.Degrees(20.0),
        zoom = UiConfig.MapStart.Level(5.0),
        label = UiConfig.MapStart.Label("Fixture")
      ),
      setupDue = UiConfig.SetupDue(literal = false),
      buildId = BuildId("s4-fixture"),
      baseMapSource = UiConfig.BaseMapSource("online"),
      mapLanguage = UiConfig.MapLanguage("en"),
      agentsEnabled = UiConfig.AgentsEnabled(literal = false)
    )

  def session: Session =
    Session(
      principal = Session.Principal.Local,
      permissions = Vector(
        Session.Name("instance.read"),
        Session.Name("catalogue.read"),
        Session.Name("library.read"),
        Session.Name("media.read")
      ),
      operations = Vector.empty
    )

  def info: Info = Info(name = Info.Name("Histmersion"), version = Info.Version("fixture"))

  def field: Field =
    Field(
      key = Field.Key("histmersion.ui.theme"),
      section = Field.Section("ui"),
      kind = Field.Kind.Text,
      doc = Field.Doc("histmersion.ui.theme"),
      default = Some(Field.Value("\"system\"")),
      value = None,
      effective = Some(Field.Value("\"system\"")),
      source = Field.Source.Default,
      envVar = None,
      restart = None,
      credential = None,
      locked = None,
      resolved = None
    )

  def page: Page =
    Page(
      file = None,
      exists = Page.Exists(literal = true),
      version = Page.Version("v1"),
      sections = Vector(Page.Section(id = Field.Section("ui"), doc = Field.Doc("Page"), fields = Vector(field))),
      problems = Vector.empty,
      restartable = Page.Restartable(literal = false),
      setupDue = Page.SetupDue(literal = false)
    )

  def pageWith(field: Field): Page = page.modify(_.sections.each.fields).setTo(Vector(field))

  def written: Written =
    Written(
      file = Written.File("scratch.conf"),
      changed = Vector(field.key),
      unchanged = Vector.empty,
      backup = None,
      version = Page.Version("v2"),
      created = Written.Created(literal = false),
      restart = Vector.empty,
      warnings = Vector.empty,
      reload = None,
      restartable = Page.Restartable(literal = false)
    )

  def exported: Vector[WireSample] = Vector(
    WireSample.of(WireSample.File("settings/config"), uiConfig),
    WireSample.of(WireSample.File("settings/session"), session),
    WireSample.of(WireSample.File("settings/version"), info),
    WireSample.of(WireSample.File("settings/page"), page),
    WireSample.of(WireSample.File("settings/written"), written)
  )
