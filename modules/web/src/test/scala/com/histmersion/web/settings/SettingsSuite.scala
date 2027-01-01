package com.histmersion
package web.settings

import api.kernel.operation.{Command, Permission}
import api.kernel.style.Class
import api.plugins.PluginsReport
import api.samples.settings.SettingsSamples
import api.settings.{Field, Page, Write, Written}
import web.kernel.entitlement.Entitlements
import web.kernel.map.{Bounds, Latitude, Longitude}
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.HashState
import web.shell.{Route, SettingsSection, Shell, Theme}
import web.windows.UiState

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.{render, HtmlElement, Var}
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{document, Element, Event, HTMLButtonElement, HTMLInputElement}

import scala.collection.mutable.ArrayBuffer

final class SettingsSuite extends FunSuite:
  private val writer = Entitlements.of(Vector(Permission.Name("settings.read"), Permission.Name("settings.write")))
  private val reader = Entitlements.of(Vector(Permission.Name("settings.read")))
  private val title = Field.Key("histmersion.ui.title")
  private val fixture = Page(
    file = None,
    exists = Page.Exists(literal = false),
    version = Page.Version("first"),
    sections = Vector(
      Page.Section(
        Field.Section("ui"),
        Field.Doc("Page settings"),
        Vector(
          field(title, Field.Kind.Text, Field.Value("\"Before\"")),
          field(Field.Key("histmersion.ui.limit"), Field.Kind.Number, Field.Value("30")),
          field(Field.Key("histmersion.ui.enabled"), Field.Kind.Flag, Field.Value("false")),
          field(Field.Key("histmersion.ui.tags"), Field.Kind.Items, Field.Value("[\"a\",\"b\"]")),
          field(Field.Key("histmersion.ui.map-start.mode"), Field.Kind.Text, Field.Value("\"place\"")),
          field(Field.Key("histmersion.ui.map-start.lat"), Field.Kind.Number, Field.Value("41.5")),
          field(Field.Key("histmersion.ui.map-start.lon"), Field.Kind.Number, Field.Value("12.25")),
          field(Field.Key("histmersion.ui.map-start.zoom"), Field.Kind.Number, Field.Value("6")),
          field(Field.Key("histmersion.ui.map-start.label"), Field.Kind.Text, Field.Value("\"Latium\""))
        )
      ),
      Page.Section(
        Field.Section("acquire"),
        Field.Doc(""),
        Vector(field(Field.Key("histmersion.acquire.contact-email"), Field.Kind.Text, Field.Value("\"\"")))
      )
    ),
    problems = Vector.empty,
    restartable = Page.Restartable(literal = false),
    setupDue = Page.SetupDue(literal = true)
  )

  private def field(key: Field.Key, kind: Field.Kind, default: Field.Value): Field = Field(
    key,
    Field.Section("ui"),
    kind,
    Field.Doc("Described by the server"),
    default = Some(default),
    value = None,
    effective = Some(default),
    Field.Source.Default,
    None,
    None,
    None,
    None,
    resolved = None
  )

  private def plugin(id: PluginsReport.Id, provides: Vector[PluginsReport.Provides], on: Boolean) =
    PluginsReport.Entry(
      id,
      PluginsReport.Version("1"),
      PluginsReport.SpiVersion(26),
      if on then PluginsReport.Enabled(literal = true) else PluginsReport.Enabled(literal = false),
      if on then PluginsReport.State.Registered else PluginsReport.State.Disabled,
      provides,
      Vector.empty
    )

  private val report = PluginsReport(
    PluginsReport.SpiVersion(26),
    Vector(
      plugin(PluginsReport.Id("archive-org"), Vector(PluginsReport.Provides("source-fetcher:archive-org")), on = true),
      plugin(PluginsReport.Id("media-met"), Vector(PluginsReport.Provides("media-collection:met")), on = true),
      plugin(PluginsReport.Id("oabooks"), Vector(PluginsReport.Provides("source-fetcher:oapen")), on = false)
    ),
    Vector.empty,
    Vector.empty,
    Some(
      PluginsReport.Installed(
        PluginsReport.Digest("9f084c1a4f2b630d4d1b64edc58e8d0d57abde3ddd3c6cbf33de216711d878a2"),
        PluginsReport.SpiVersion(26),
        PluginsReport.Mode.Jvm,
        Vector(
          PluginsReport.Jar(
            PluginsReport.File("histmersion-plugin-oabooks_3-0.5.0.jar"),
            PluginsReport.Sha256("05347b70606d075b96778e6e274a2f7a65964aabd3c8f51b5031c464bc744b75"),
            Vector(PluginsReport.Id("oabooks"))
          ),
          PluginsReport.Jar(
            PluginsReport.File("histmersion-plugin-scadu_3-0.5.0.jar"),
            PluginsReport.Sha256("f57abb324d1b4177322d04aa571cf80bc3e24b62f6ed0e4abffeadbea8a081c2"),
            Vector(PluginsReport.Id("scadu"))
          )
        ),
        Vector.empty,
        Some(PluginsReport.Kit("0.0.0-SNAPSHOT")),
        Some(PluginsReport.LinkedAt("2026-12-29T23:04:53Z"))
      )
    )
  )

  private def settings(transport: Fetcher): Settings = Settings(transport, Var(Theme.System), HashState[UiState])

  private def mounted(element: HtmlElement)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, element)
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def input(container: Element, relative: String): HTMLInputElement =
    container.querySelector(s"[data-key='$relative'] input") match
      case found: HTMLInputElement => found
      case _                       => fail(s"no input for $relative")

  private def button(container: Element, text: String): HTMLButtonElement =
    val listed = container.querySelectorAll("button")
    Vector
      .tabulate(listed.length)(listed(_))
      .collectFirst {
        case found: HTMLButtonElement if found.textContent.startsWith(text) => found
      }
      .getOrElse(fail(s"no button '$text'"))

  private def entered(field: HTMLInputElement, text: String): Unit =
    field.value = text
    val _ = field.dispatchEvent(new Event("input"))

  private def opened(container: Element): Unit =
    container.querySelector("input[aria-label='Find a setting']") match
      case found: HTMLInputElement => entered(found, "ui.")
      case _                       => fail("no search box")

  test("About's health rows carry master's coloured dot; other rows carry none"):
    assertEquals(Installation.health("Health", Installation.Row("Overall" -> "ok", None, 0)), Some(Class.HealthOk))
    assertEquals(
      Installation.health("Health", Installation.Row("Database" -> "unreachable", None, 0)),
      Some(Class.HealthDown)
    )
    assertEquals(Installation.health("Health", Installation.Row("Converter" -> "ok", None, 0)), None)
    assertEquals(Installation.health("Server", Installation.Row("Overall" -> "ok", None, 0)), None)

  test("the server's kinds drive controls and undo restores their state"):
    val transport = Fetcher.scripted(_ => Fetcher.Answer.Answered(200, writeToString(fixture)))
    mounted(settings(transport).element(SettingsSection.Advanced, writer)) { container =>
      opened(container)
      assertEquals(input(container, "ui.title").value, "Before")
      assertEquals(input(container, "ui.limit").getAttribute("inputmode"), "decimal")
      assertEquals(input(container, "ui.enabled").`type`, "checkbox")
      assertEquals(input(container, "ui.tags").value, "[\"a\",\"b\"]")
      assert(button(container, "Save").disabled)
      entered(input(container, "ui.title"), "After")
      assertEquals(button(container, "Save").textContent, "Save the change")
      assert(!button(container, "Save").disabled)
      button(container, "Undo").click()
      assertEquals(input(container, "ui.title").value, "Before")
      assert(button(container, "Save").disabled)
    }

  test("save sends only changed keys with the version and retains a failed draft"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      if call.method == Command.Method.Get then Fetcher.Answer.Answered(200, writeToString(fixture))
      else Fetcher.Answer.Unreachable
    }
    mounted(settings(transport).element(SettingsSection.Advanced, writer)) { container =>
      opened(container)
      entered(input(container, "ui.title"), "After")
      button(container, "Save").click()
      val sent = calls.filter(_.method == Command.Method.Post).toVector
      assertEquals(sent.size, 1)
      assertEquals(sent.head.path, "/api/settings")
      val write = readFromString[Write](sent.head.body.getOrElse(fail("no body")))
      assertEquals(write.changes.map(_.key), Vector(title))
      assertEquals(write.version, Some(Page.Version("first")))
      assertEquals(write.literalConsent, Write.LiteralConsent(literal = false))
      assertEquals(write.reload, Write.Reload(literal = true))
      assertEquals(input(container, "ui.title").value, "After")
      assert(container.textContent.contains("server does not answer"))
    }

  test("a successful save rereads the catalogue and keeps its restart notice"):
    val written = SettingsSamples.written
      .modify(_.changed)
      .setTo(Vector(title))
      .modify(_.version)
      .setTo(Page.Version("second"))
      .modify(_.restart)
      .setTo(Vector(Written.RestartNote(title, Field.Restart("restart reason"))))
    val transport = Fetcher.scripted(call =>
      Fetcher.Answer
        .Answered(200, if call.method == Command.Method.Get then writeToString(fixture) else writeToString(written))
    )
    mounted(settings(transport).element(SettingsSection.Advanced, writer)) { container =>
      opened(container)
      entered(input(container, "ui.title"), "After")
      button(container, "Save").click()
      assert(button(container, "Save").disabled)
      assert(container.textContent.contains("This setting takes effect when the server restarts: ui.title."))
      assert(container.textContent.contains("Restart it the way you started it."))
    }

  test("a reader sees values and no write controls"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      Fetcher.Answer.Answered(200, writeToString(fixture))
    }
    mounted(settings(transport).element(SettingsSection.Advanced, reader)) { container =>
      opened(container)
      assert(container.textContent.contains("Before"))
      assertEquals(container.querySelectorAll(".setting-row input").length, 0)
      assert(!container.textContent.contains("Use the default"))
      assert(calls.forall(_.method == Command.Method.Get))
    }

  test("without settings.read no request is made"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Unreachable }
    mounted(settings(transport).element(SettingsSection.Advanced, Entitlements.none)) { container =>
      assert(container.textContent.contains("not permitted"))
      assertEquals(calls.toVector, Vector.empty)
    }

  test("the contact e-mail card names its setting and saves it alone"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      if call.path.startsWith("/api/plugins") then Fetcher.Answer.Answered(200, writeToString(report))
      else if call.method == Command.Method.Get then Fetcher.Answer.Answered(200, writeToString(fixture))
      else Fetcher.Answer.Unreachable
    }
    mounted(settings(transport).element(SettingsSection.Finders, writer)) { container =>
      assert(container.textContent.contains("Your contact e-mail"))
      assert(container.textContent.contains("E-mail address"))
      assert(container.textContent.contains("Leave it empty to stay anonymous."))
      assert(container.textContent.contains("Internet Archive"))
      entered(input(container, "acquire.contact-email"), "me@example.org")
      button(container, "Save the change").click()
      val write =
        readFromString[Write](calls.filter(_.method == Command.Method.Post).head.body.getOrElse(fail("no body")))
      assertEquals(write.changes.map(_.key), Vector(Field.Key("histmersion.acquire.contact-email")))
    }

  test("the finders card lists the plugins that fetch sources, each a flag the server accepts"):
    val cards = Settings.cards(SettingsSection.Finders, Some(report))
    assertEquals(cards.map(_.title), Vector("Your contact e-mail", "Where to look for a paper's free copy"))
    val flags = cards(1).items
    assertEquals(
      flags.map(_.key),
      Vector(Field.Key("histmersion.plugins.archive-org.enabled"), Field.Key("histmersion.plugins.oabooks.enabled"))
    )
    assertEquals(flags.map(_.name), Vector("Internet Archive", "Oabooks"))
    assertEquals(flags.flatMap(_.missing).map(_.kind), Vector(Field.Kind.Flag, Field.Kind.Flag))
    assertEquals(flags.flatMap(_.missing).map(_.default), Vector(Some(Field.Value("true")), Some(Field.Value("false"))))

  test("a setting the page lists wins over the flag made up for a plugin"):
    val listed = field(Field.Key("histmersion.plugins.archive-org.enabled"), Field.Kind.Flag, Field.Value("false"))
    val page =
      fixture.modify(_.sections).using(_ :+ Page.Section(Field.Section("plugins"), Field.Doc(""), Vector(listed)))
    val item = Settings.cards(SettingsSection.Finders, Some(report))(1).items.head
    assertEquals(Settings.field(page, item), Some(listed))
    assertEquals(Settings.field(fixture, item), item.missing)
    val undefaulted = listed.modify(_.default).setTo(None)
    val bare =
      fixture.modify(_.sections).using(_ :+ Page.Section(Field.Section("plugins"), Field.Doc(""), Vector(undefaulted)))
    assertEquals(Settings.field(bare, item).flatMap(_.default), Some(Field.Value("true")))

  test("the plugins card describes each plugin by its state and what it provides"):
    val items = Settings.cards(SettingsSection.Plugins, Some(report)).head.items
    assertEquals(
      items.map(_.help),
      Vector(Some("Working · Finds papers"), Some("Working · Pictures"), Some("Turned off · Finds papers"))
    )
    assertEquals(items.map(_.name), Vector("Internet Archive", "Pictures: Met", "Oabooks"))

  test("added to this install lists the linked plugin set and its jars, or first-party plugins only"):
    mounted(Installation.addedLines(report)) { container =>
      val lines = container.querySelectorAll("p")
      assertEquals(
        Vector.tabulate(lines.length)(lines(_).textContent),
        Vector(
          "9f084c1a4f2b… · 2 jars (jvm): histmersion-plugin-oabooks_3-0.5.0.jar, histmersion-plugin-scadu_3-0.5.0.jar",
          "histmersion-plugin-oabooks_3-0.5.0.jar",
          "histmersion-plugin-scadu_3-0.5.0.jar"
        )
      )
    }
    mounted(Installation.addedLines(report.modify(_.set).setTo(None))) { container =>
      assertEquals(container.textContent, "first-party plugins only (digest e3b0c44298fc…)")
    }

  test("the save button counts the changes and the saved line says where they went"):
    assertEquals(Vector(0, 1, 3).map(Settings.saveLabel), Vector("Save", "Save the change", "Save 3 changes"))
    val nothing = SettingsSamples.written.modify(_.changed).setTo(Vector.empty)
    assertEquals(Settings.savedLine(nothing), "Nothing to save: the settings file already says so.")
    val one = SettingsSamples.written.modify(_.changed).setTo(Vector(title)).modify(_.restart).setTo(Vector.empty)
    assert(Settings.savedLine(one).startsWith("Saved in the settings file ("))
    assertEquals(
      Settings.restartText(Vector(title, Field.Key("histmersion.ui.limit"))),
      "These settings take effect when the server restarts: ui.title, ui.limit."
    )

  test("an advanced block opens on a click or on a search that matches one of its settings"):
    val fields = fixture.sections.head.fields
    assert(!Settings.opened(opened = false, query = Draft.Text(""), fields = fields))
    assert(Settings.opened(opened = true, query = Draft.Text(""), fields = fields))
    assert(Settings.opened(opened = false, query = Draft.Text("title"), fields = fields))
    assert(!Settings.opened(opened = false, query = Draft.Text("nowhere"), fields = fields))
    assertEquals(Settings.sectionName("ui"), "The web page")
    assertEquals(Settings.sectionName("merge-history"), "Merge history")

  test("a row's status says whether it is the default, changed, or back to the default"):
    val plain = field(title, Field.Kind.Text, Field.Value("\"Before\""))
    assertEquals(SettingControl.standing(plain, None), "The default: Before.")
    assertEquals(SettingControl.standing(plain, Some(Some(Draft.Text("After")))), "Changed — not saved yet.")
    assertEquals(SettingControl.standing(plain, Some(None)), "Back to the default when saved.")
    val flag = field(Field.Key("histmersion.ui.enabled"), Field.Kind.Flag, Field.Value("true"))
    assertEquals(SettingControl.standing(flag, None), "On by default.")
    val filed = plain.modify(_.source).setTo(Field.Source.File)
    assertEquals(SettingControl.standing(filed, None), "Set in the settings file. Default: Before.")

  test("plugins and settings are named in words"):
    assertEquals(SettingControl.pluginName("ai-anthropic"), "AI provider: Anthropic")
    assertEquals(SettingControl.pluginName("oa-landing"), "Open access: publishers' own pages")
    assertEquals(SettingControl.pluginName("calibre"), "Calibre")
    assertEquals(SettingControl.nameOf(Field.Key("histmersion.backups.request-wait-seconds")), "Request wait seconds")
    assertEquals(SettingControl.relative(Field.Key("histmersion.ui.theme")), "ui.theme")

  test("a key's reference is checked before it is written"):
    assertEquals(
      KeyReference.reference(KeyReference.Environment, "  "),
      Left("Write its name, e.g. HISTMERSION_CORE_KEY.")
    )
    assertEquals(
      KeyReference.reference(KeyReference.Environment, "not a name"),
      Left("not a name is not an environment variable's name.")
    )
    assertEquals(KeyReference.reference(KeyReference.Environment, " CORE_KEY "), Right(Draft.Text("env:CORE_KEY")))
    assertEquals(
      KeyReference.reference(KeyReference.Keepassxc, "Work/CORE#password"),
      Right(Draft.Text("keepassxc:Work/CORE#password"))
    )
    assertEquals(KeyReference.of("1password"), KeyReference.OnePassword)
    assertEquals(KeyReference.of("nothing"), KeyReference.Environment)

  test("keys are named after their plugin or their purpose"):
    assertEquals(
      KeyReference.name(Field.Key("histmersion.plugins.media-europeana.api-key")),
      "Pictures: Europeana: API key"
    )
    assertEquals(KeyReference.name(Field.Key("histmersion.db.password")), "The database's password")
    assertEquals(KeyReference.name(Field.Key("histmersion.some.thing")), "Some thing")

  test("the start place reads the map-start settings and writes all five back"):
    val start = StartPlace.of(fixture)
    assertEquals(start.mode, StartPlace.Mode.Place)
    assertEquals(start.label, "Latium")
    assertEquals(start.describe, "It opens at Latium (zoom 6).")
    assertEquals(
      start.choosing(StartPlace.Mode.Last).describe,
      "The first time, and in a new browser, it opens at Latium."
    )
    assertEquals(
      start.changes.map(_.key),
      Vector(
        Field.Key("histmersion.ui.map-start.mode"),
        Field.Key("histmersion.ui.map-start.lat"),
        Field.Key("histmersion.ui.map-start.lon"),
        Field.Key("histmersion.ui.map-start.zoom"),
        Field.Key("histmersion.ui.map-start.label")
      )
    )
    assertEquals(StartPlace.of(fixture.modify(_.sections).setTo(Vector.empty)), StartPlace.anatolia)
    assertEquals(StartPlace.rounded(37.123456), "37.1235")
    assertEquals(StartPlace.rounded(5.0), "5")

  test("a place's geometry gives the start place its centre and a zoom that frames it"):
    val polygon = """{"type":"Polygon","coordinates":[[[10,40],[14,40],[14,44],[10,44],[10,40]]]}"""
    val found = StartPlace.bounds(polygon).getOrElse(fail("no bounds"))
    assertEquals(
      (found.west.inDegrees, found.south.inDegrees, found.east.inDegrees, found.north.inDegrees),
      (10.0, 40.0, 14.0, 44.0)
    )
    val (centre, zoom) = StartPlace.view(polygon).getOrElse(fail("no view"))
    assertEquals((centre.latitude.inDegrees, centre.longitude.inDegrees), (42.0, 12.0))
    assertEquals(zoom.inLevels, 7.0)
    assertEquals(StartPlace.view("""{"type":"Point","coordinates":[30.5,37.25]}""").map(_._2.inLevels), Some(9.0))
    assertEquals(StartPlace.bounds("""{"type":"Point","coordinates":[]}"""), None)
    val world = Bounds(
      west = Longitude.degrees(-180),
      south = Latitude.degrees(-80),
      east = Longitude.degrees(180),
      north = Latitude.degrees(80)
    )
    assertEquals(StartPlace.zoomFor(world).inLevels, 2.0)

  test("the disk meter shows Histmersion's share of the free space"):
    assertEquals(DataPage.share(used = 0, free = 100), 0)
    assertEquals(DataPage.share(used = 50, free = 0), 100)
    assertEquals(DataPage.share(used = 25, free = 100), 25)
    assertEquals(DataPage.share(used = 500, free = 100), 100)
    assertEquals(DataPage.human(999), "999 B")
    assertEquals(DataPage.human(7_000_000_000L), "7.0 GB")
    assertEquals(DataPage.kinds, Set("basemap-fetch", "init", "places-fetch", "events-import", "media-import"))

  test("the settings side lists the rarely needed sections under their own heading"):
    assertEquals(Shell.groupBefore(Route.Settings(SettingsSection.People)), Some("Rarely needed"))
    assertEquals(Shell.groupBefore(Route.Settings(SettingsSection.Advanced)), None)
    assertEquals(Shell.groupBefore(Route.Settings(SettingsSection.General)), None)
    assertEquals(Shell.groupBefore(Route.Explore), None)
    assertEquals(SettingsSection.values.map(_.slug).toVector.distinct.size, SettingsSection.values.length)
    assertEquals(SettingsSection.Finders.slug, "sources")
    assertEquals(SettingsSection.Agents.slug, "ai")

  test("the credits name the base map drawn now, or say none is drawn"):
    assertEquals(Installation.drawnNow(Vector.empty).markup, "No base map is drawn.")
    assertEquals(
      Installation.drawnNow(Vector("© OpenStreetMap contributors", "Esri")).markup,
      "© OpenStreetMap contributors · Esri"
    )

  test("the plugins section gives every plugin with declared settings a card of its own, without its switch"):
    def plugin(key: Field.Key, kind: Field.Kind): Field = Field(
      key = key,
      section = Field.Section("plugins"),
      kind = kind,
      doc = Field.Doc(""),
      default = None,
      value = None,
      effective = None,
      source = Field.Source.Default,
      envVar = None,
      restart = None,
      credential = None,
      locked = None,
      resolved = None
    )
    val fields = Vector(
      plugin(Field.Key("histmersion.plugins.calibre.library"), Field.Kind.Text),
      plugin(Field.Key("histmersion.plugins.calibre.enabled"), Field.Kind.Flag),
      plugin(Field.Key("histmersion.plugins.oabooks.enabled"), Field.Kind.Flag)
    )
    val page = Page(
      None,
      Page.Exists(literal = false),
      Page.Version("version"),
      Vector(Page.Section(Field.Section("plugins"), Field.Doc("Plugins"), fields)),
      Vector.empty,
      Page.Restartable(literal = false),
      Page.SetupDue(literal = true)
    )
    val cards = Settings.pluginCards(Some(page))
    assertEquals(cards.map(_.title), Vector(SettingControl.pluginName("calibre")))
    assertEquals(cards.flatMap(_.items).map(_.key), Vector(Field.Key("histmersion.plugins.calibre.library")))
    assertEquals(Settings.pluginCards(None), Vector.empty)
