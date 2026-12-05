package com.histmersion.config.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.{Page, Reload, Reloader, Restarter, Setting, SettingsFile, SettingsService}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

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
    val file = SettingsFile.InMemory(AtomicReference(None))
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
    val file = SettingsFile.InMemory(AtomicReference(None))
    val settings = LayeredSettings(layers, catalogue, file)
    val _ = file.replace(ReferenceConf.read[Page.File.Text]("histmersion.ui.title = {"))
    assert(settings.reread().isLeft)
    assertEquals(title(settings), Some(ReferenceConf.read[Setting.Value]("\"Histmersion\"")))
    assertEquals(settings.file.presence, Page.File.Presence.Missing)

  test("the included files are gathered through the settings file, nested ones too, a missing one skipped"):
    val file = SettingsFile.InMemory(
      AtomicReference(None),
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
      AtomicReference(Some(ReferenceConf.read[Page.File.Text]("include \"ui.conf\""))),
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
    val page = service(LayeredSettings(layers, catalogue, SettingsFile.InMemory(AtomicReference(None))))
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
