package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.Setting
import munit.FunSuite

final class LayersSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    # Where the server listens.
      |    host = ["127.0.0.1"]
      |    host = ${?HISTMERSION_BIND}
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

  private def layers(user: Option[String], environment: Map[String, String]): Layers =
    Layers.of(reference, user, environment).fold(problem => fail(problem.toString), identity)

  private def reading(found: Layers, key: String): Setting.Reading =
    found
      .readings(ReferenceConf.of(reference).catalogue)
      .find(_.setting.key == ReferenceConf.read[Setting.Key](key))
      .getOrElse(fail(s"no $key"))

  private def value(text: String): Option[Setting.Value] = Some(ReferenceConf.read[Setting.Value](text))

  test("a setting set nowhere is its default"):
    val found = reading(layers(None, Map.empty), "histmersion.ui.title")
    assertEquals(
      (found.inFile, found.effective, found.source),
      (None, value("\"Histmersion\""), Setting.Source.Default)
    )

  test("the user file overrides the default and is shown as the file's value"):
    val found = reading(layers(Some("histmersion.ui.title = Mine"), Map.empty), "histmersion.ui.title")
    assertEquals(
      (found.inFile, found.effective, found.source),
      (value("\"Mine\""), value("\"Mine\""), Setting.Source.File)
    )

  test("the environment overrides the user file, which stays shown as written"):
    val found = reading(
      layers(Some("histmersion.server.port = 9000"), Map("HISTMERSION_PORT" -> "9100")),
      "histmersion.server.port"
    )
    assertEquals(
      (found.inFile, found.effective, found.source),
      (value("9000"), value("\"9100\""), Setting.Source.Environment)
    )

  test("a list setting reads its variable as comma-separated items"):
    val found =
      reading(layers(None, Map("HISTMERSION_BIND" -> "127.0.0.1, 100.101.102.103")), "histmersion.server.host")
    assertEquals(found.effective, value("[\"127.0.0.1\",\"100.101.102.103\"]"))

  test("a variable no setting names is not read, and system properties never are"):
    val found = layers(None, Map("HISTMERSION_UNKNOWN" -> "x"))
    assertEquals(found.resolved.hasPath("histmersion.unknown"), false)
    assertEquals(found.resolved.hasPath("java.version"), false)

  test("an unreadable user file is refused with the line it fails on"):
    assertEquals(
      Layers.of(reference, Some("histmersion {\n  ui {\n    title = \n"), Map.empty).left.map(_.outcome.toString),
      Left("Usage")
    )
    val line = Layers.of(reference, Some("histmersion {\n  ui {\n    title = \n"), Map.empty) match
      case Left(Setting.Problem.Unreadable(at)) => at
      case Right(_)                             => fail("an unreadable file was read")
    assert(line.isDefined)

  test("the bundled reference.conf layers without a user file or environment"):
    val bundled = ReferenceConf.bundled(getClass.getClassLoader)
    val text = String(getClass.getClassLoader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")
    val found = Layers.of(text, None, Map.empty).fold(problem => fail(problem.toString), identity)
    assert(found.readings(bundled.catalogue).forall(_.source == Setting.Source.Default))
