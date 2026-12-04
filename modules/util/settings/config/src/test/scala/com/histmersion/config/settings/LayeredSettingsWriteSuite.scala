package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.{Page, Setting, SettingsFile, Write}
import hearth.kindlings.sconfigderivation.ConfigWriter
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class LayeredSettingsWriteSuite extends FunSuite:
  import LayeredSettingsWriteSuite.*

  test("a first write creates the file under its header, and the page reads the new value"):
    val (settings, file) = opened(None)
    val written =
      settings.write(change(set(title, "Mine")), Vector.empty, Page.Restart.Manual).getOrElse(fail("refused"))
    assertEquals((written.changed, written.created, written.backup), (Vector(title), Write.Created.Created, None))
    assertEquals(
      text(file),
      Some(SettingsText.header + "histmersion {\n  ui {\n    title = \"Mine\"\n  }\n}\n")
    )
    assertEquals(written.file.version, file.get.map(_.version).getOrElse(Page.File.Version.missing))
    assertEquals(inFile(settings, title), Some(ReferenceConf.read[Setting.Value]("\"Mine\"")))

  test("a write keeps the file's comments and layout, backs it up, and an equal value is left unchanged"):
    val before = "# mine\nhistmersion.server.port = 8000 # the port\nhistmersion.ui.title = Old\n"
    val (settings, file) = opened(Some(before))
    val written =
      settings.write(change(set(port, "8001")), Vector.empty, Page.Restart.Manual).getOrElse(fail("refused"))
    assertEquals(
      (written.changed, written.backup, written.restarts),
      (
        Vector(port),
        Some(Write.Backup("histmersion.conf.bak")),
        Vector(Write.Restarted(port, Setting.Restart.Listener))
      )
    )
    assertEquals(text(file), Some("# mine\nhistmersion.server.port = 8001 # the port\nhistmersion.ui.title = Old\n"))
    val again = settings.write(change(set(port, "8001")), Vector.empty, Page.Restart.Manual).getOrElse(fail("refused"))
    assertEquals((again.changed, again.unchanged), (Vector.empty, Vector(port)))

  test("unsetting removes the value and the blocks it leaves empty"):
    val (settings, file) = opened(Some("histmersion {\n  ui {\n    title = Old\n  }\n}\n"))
    val written = settings
      .write(change(Write.Edit.Unset(title)), Vector.empty, Page.Restart.Manual)
      .getOrElse(fail("refused"))
    assertEquals(written.changed, Vector(title))
    assertEquals(text(file).map(_.trim), Some(""))
    assertEquals(inFile(settings, title), None)

  test("a plugin's own setting, in an open block, is written and read back as a setting of its section"):
    val (settings, _) = opened(None)
    val key = Setting.Key("histmersion.plugins.demo.endpoint")
    val written = settings.write(change(set(key, "https://example.org")), Vector.empty, Page.Restart.Manual)
    assertEquals(written.map(_.changed), Right(Vector(key)))
    val reading = settings.readings.toOption.flatMap(_.find(_.setting.key == key))
    assertEquals(
      reading.map(found => (found.setting.section, found.source, found.inFile)),
      Some(
        (
          Setting.Section("plugins"),
          Setting.Source.File,
          Some(ReferenceConf.read[Setting.Value]("\"https://example.org\""))
        )
      )
    )

  test("a value of the wrong kind, a substitution and a stale version are refused, and nothing is written"):
    val before = "histmersion.ui.title = ${?SOMEWHERE}\n"
    val (settings, file) = opened(Some(before))
    assertEquals(
      settings.write(change(set(port, "many"), set(title, "Mine")), Vector.empty, Page.Restart.Manual),
      Left(
        NonEmptyVector.of(
          Write.Problem.WrongKind(port, Setting.Kind.Number),
          Write.Problem.Substituted(title)
        )
      )
    )
    val stale = Page.File.Version("0123")
    assertEquals(
      settings.write(
        Write(NonEmptyVector.one(set(port, "8001")), Some(stale), Write.Consent.Withheld),
        Vector.empty,
        Page.Restart.Manual
      ),
      Left(NonEmptyVector.one(Write.Problem.Changed(expected = stale, found = file.get.map(_.version).get)))
    )
    assertEquals(text(file), Some(before))

object LayeredSettingsWriteSuite:
  def reference: String =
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

  def port: Setting.Key = Setting.Key("histmersion.server.port")
  def title: Setting.Key = Setting.Key("histmersion.ui.title")

  def opened(user: Option[String]): (LayeredSettings, AtomicReference[Option[Page.File.Text]]) =
    val layers = Layers
      .of(reference, Layers.UserFile(path = Some("/home/a/histmersion.conf"), text = user), Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val file = AtomicReference(user.map(ReferenceConf.read[Page.File.Text]))
    (LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(file)), file)

  def set(key: Setting.Key, typed: String): Write.Edit = Write.Edit.Set(key, ReferenceConf.read[Write.Typed](typed))

  def change(first: Write.Edit, more: Write.Edit*): Write =
    Write(NonEmptyVector.of(first, more*), expected = None, consent = Write.Consent.Withheld)

  def text(file: AtomicReference[Option[Page.File.Text]]): Option[String] =
    file.get.map(written => ConfigWriter[Page.File.Text].to(written).unwrapped.toString)

  def inFile(settings: LayeredSettings, key: Setting.Key): Option[Setting.Value] =
    settings.readings.toOption.flatMap(_.find(_.setting.key == key)).flatMap(_.inFile)
