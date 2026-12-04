package com.histmersion.config.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.{Page, Setting, SettingsFile, SettingsService}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class LayeredSettingsSuite extends FunSuite:
  private val reference =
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
    val page = SettingsService(
      LayeredSettings(layers, catalogue, SettingsFile.InMemory(AtomicReference(None))),
      Page.Restart.Manual
    )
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
