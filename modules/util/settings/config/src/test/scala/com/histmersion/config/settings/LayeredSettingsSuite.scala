package com.histmersion
package config.settings

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.config.NewtypeConfig.given
import util.database.SharedState
import util.settings.{Catalogue, Page, Reload, Reloader, Restarter, Setting, SettingsFile, SettingsService}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class LayeredSettingsSuite extends FunSuite:
  private def service(settings: LayeredSettings): SettingsService =
    SettingsService(settings, Reloader.unchanged(Reload.Generation(0L), settings.file), Restarter.manual)

  private def title(settings: LayeredSettings): Option[Setting.Value] =
    service(settings)
      .page(Some(ReferenceConf.read[Setting.Key]("histmersion.ui")))(using Granted.SettingsRead(Principal.Anonymous))
      .fold(problems => fail(problems.toString), identity)
      .sections
      .flatMap(_.readings)
      .headOption
      .flatMap(_.effective)

  test("the page shows the file as last read: a change on disk appears once the settings are reread"):
    val catalogue = ReferenceConf.of(reference).catalogue
    val layers = Layers
      .of(reference, user = Layers.UserFile(path = None, text = None), environment = Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val file = SettingsFile.InMemory(SharedState(None))
    val settings = LayeredSettings(layers, catalogue, file)
    val _ = file.replace(ReferenceConf.read[Page.File.Text]("histmersion.ui.title = \"Mine\""))
    assertEquals(title(settings), Some(ReferenceConf.read[Setting.Value]("\"Histmersion\"")))
    val reread = settings.reread().fold(problems => fail(problems.toString), identity)
    assertEquals(title(settings), Some(ReferenceConf.read[Setting.Value]("\"Mine\"")))
    assertEquals(reread.file, settings.file)
    assertEquals(settings.file.presence, Page.File.Presence.Exists)

  test("a file that no longer parses is not taken: the page keeps what it showed"):
    val catalogue = ReferenceConf.of(reference).catalogue
    val layers = Layers
      .of(reference, user = Layers.UserFile(path = None, text = None), environment = Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val file = SettingsFile.InMemory(SharedState(None))
    val settings = LayeredSettings(layers, catalogue, file)
    val _ = file.replace(ReferenceConf.read[Page.File.Text]("histmersion.ui.title = {"))
    assert(settings.reread().isLeft)
    assertEquals(title(settings), Some(ReferenceConf.read[Setting.Value]("\"Histmersion\"")))
    assertEquals(settings.file.presence, Page.File.Presence.Missing)

  test("the included files are gathered through the settings file, nested ones too, a missing one skipped"):
    val file = SettingsFile.InMemory(
      SharedState(None),
      Map(
        Setting.Lock.File("a.conf") -> ReferenceConf.read[Page.File.Text]("include \"b.conf\"\ninclude \"gone.conf\""),
        Setting.Lock.File("b.conf") -> ReferenceConf.read[Page.File.Text]("histmersion.server.port = 8300")
      )
    )
    val written = Some(ReferenceConf.read[Page.File.Text]("include \"a.conf\""))
    assertEquals(
      LayeredSettings.included(written, file).map(_.keySet),
      Right(Set(Setting.Lock.File("a.conf"), Setting.Lock.File("b.conf")))
    )

  test("a reread reads the included files again: a value changed in one appears, locked as included"):
    val catalogue = ReferenceConf.of(reference).catalogue
    val layers = Layers
      .of(reference, user = Layers.UserFile(path = None, text = None), environment = Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val file = SettingsFile.InMemory(
      SharedState(Some(ReferenceConf.read[Page.File.Text]("include \"ui.conf\""))),
      Map(Setting.Lock.File("ui.conf") -> ReferenceConf.read[Page.File.Text]("histmersion.ui.title = Included"))
    )
    val settings = LayeredSettings(layers, catalogue, file)
    val reread = settings.reread().fold(problems => fail(problems.toString), identity)
    assertEquals(title(settings), Some(ReferenceConf.read[Setting.Value]("\"Included\"")))
    assertEquals(
      reread
        .readings(catalogue)
        .find(_.setting.key == ReferenceConf.read[Setting.Key]("histmersion.ui.title"))
        .flatMap(_.lock),
      Some(Setting.Lock.Included(Setting.Lock.File("ui.conf")))
    )

  test("a plugin's declared settings are listed under plugins, with their defaults, its secrets hidden"):
    val found = ReferenceConf.declared(
      ConfigFactory
        .parseString("enabled = false\nlimit = 5\napi-key = null\nlibrary { path = \"~/Calibre\" }")
        .atPath("histmersion.plugins.zq-tool")
    )
    val plugins = new Catalogue.Plugins:
      def declared: Vector[Setting] = found
    val layers = Layers
      .of(
        reference,
        user = Layers.UserFile(path = None, text = Some("histmersion.plugins.zq-tool.limit = 7")),
        environment = Map.empty
      )
      .fold(problem => fail(problem.toString), identity)
    val page = service(
      LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(SharedState(None)), plugins)
    )
      .page(Some(ReferenceConf.read[Setting.Key]("histmersion.plugins")))(using
        Granted.SettingsRead(Principal.Anonymous)
      )
      .fold(problems => fail(problems.toString), identity)
    val readings = page.sections.flatMap(_.readings)
    assertEquals(page.sections.map(_.id), Vector(ReferenceConf.read[Setting.Section]("plugins")))
    assertEquals(
      readings.map(reading => (reading.setting.key, reading.setting.kind, reading.setting.default)),
      Vector(
        (ReferenceConf.read[Setting.Key]("histmersion.plugins.zq-tool.api-key"), Setting.Kind.Text, None),
        (
          ReferenceConf.read[Setting.Key]("histmersion.plugins.zq-tool.enabled"),
          Setting.Kind.Flag,
          Some(ReferenceConf.read[Setting.Value]("false"))
        ),
        (
          ReferenceConf.read[Setting.Key]("histmersion.plugins.zq-tool.library.path"),
          Setting.Kind.Text,
          Some(ReferenceConf.read[Setting.Value]("\"~/Calibre\""))
        ),
        (
          ReferenceConf.read[Setting.Key]("histmersion.plugins.zq-tool.limit"),
          Setting.Kind.Number,
          Some(ReferenceConf.read[Setting.Value]("5"))
        )
      )
    )
    assertEquals(
      readings
        .find(_.setting.key == ReferenceConf.read[Setting.Key]("histmersion.plugins.zq-tool.api-key"))
        .flatMap(_.setting.credential),
      Some(Setting.Credential.Reference)
    )
    assertEquals(
      readings
        .find(_.setting.key == ReferenceConf.read[Setting.Key]("histmersion.plugins.zq-tool.limit"))
        .map(reading => (reading.inFile, reading.source)),
      Some((Some(ReferenceConf.read[Setting.Value]("7")), Setting.Source.File))
    )

  test("declared plugin settings join the catalogue once, and never shadow or add a key outside plugins"):
    val base = ReferenceConf.of(reference).catalogue
    val declared =
      ReferenceConf.declared(ConfigFactory.parseString("enabled = true").atPath("histmersion.plugins.zq-a"))
    val stray = ReferenceConf.declared(ConfigFactory.parseString("title = \"x\"").atPath("histmersion.ui"))
    val joined = base.including(declared ++ declared ++ stray)
    assertEquals(joined.settings.size, base.settings.size + 1)
    assertEquals(joined.including(declared), joined)
    assertEquals(base.including(Vector.empty), base)

  private def reference: String =
    """histmersion {
      |  server {
      |    # The port.
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |  ui {
      |    # The page's title.
      |    title = "Histmersion"
      |  }
      |}
      |""".stripMargin

  test("the settings page reads every setting through the layers, the environment winning"):
    val catalogue = ReferenceConf.of(reference).catalogue
    val layers = Layers
      .of(
        reference,
        user = Layers.UserFile(path = None, text = Some("histmersion.ui.title = \"Mine\"")),
        environment = Map("HISTMERSION_PORT" -> "9000")
      )
      .fold(problem => fail(problem.toString), identity)
    val page = service(LayeredSettings(layers, catalogue, SettingsFile.InMemory(SharedState(None))))
      .page(None)(using Granted.SettingsRead(Principal.Anonymous))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      page.sections.flatMap(_.readings).map(reading => (reading.setting.key, reading.effective, reading.source)),
      Vector(
        (
          ReferenceConf.read[Setting.Key]("histmersion.server.port"),
          Some(ReferenceConf.read[Setting.Value]("9000")),
          Setting.Source.Environment
        ),
        (
          ReferenceConf.read[Setting.Key]("histmersion.ui.title"),
          Some(ReferenceConf.read[Setting.Value]("\"Mine\"")),
          Setting.Source.File
        )
      )
    )
