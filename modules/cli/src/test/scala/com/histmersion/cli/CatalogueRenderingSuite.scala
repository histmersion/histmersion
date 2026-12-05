package com.histmersion.cli

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.Command
import com.histmersion.api.library.LibraryOperations
import com.histmersion.api.settings.SettingsOperations
import com.histmersion.api.settings.instance.InstanceOperations
import com.histmersion.kernel.boundary.cli.NewtypeCli.spelled
import munit.FunSuite

final class CatalogueRenderingSuite extends FunSuite:
  private val rendering = CatalogueRendering.every

  private def shown(markdown: Option[Markdown]): Option[String] = markdown.map(_.spelled)

  test("an instance answer renders as master's lines"):
    assertEquals(
      shown(
        rendering.markdown(
          InstanceOperations.command(InstanceOperations.Version),
          200,
          """{"name":"Histmersion","version":"next"}"""
        )
      ),
      Some("server Histmersion next")
    )
    assertEquals(
      shown(
        rendering.markdown(
          InstanceOperations.command(InstanceOperations.Health),
          200,
          """{"status":"degraded","db":"ok","schemaVersion":"116","converter":null,"warnings":["slow disk"]}"""
        )
      ),
      Some("degraded · db ok · schema 116\nwarning: slow disk")
    )
    assertEquals(
      shown(
        rendering.markdown(
          InstanceOperations.command(InstanceOperations.Session),
          200,
          """{"principal":"local","permissions":["instance.read","settings.write"],""" +
            """"operations":["version","settings_write"]}"""
        )
      ),
      Some(
        "acting as: local\npermissions: instance.read, settings.write\noperations: version, settings_write"
      )
    )

  test("a settings answer renders its report"):
    assertEquals(
      shown(
        rendering.markdown(
          SettingsOperations.command(SettingsOperations.Reload),
          200,
          """{"published":true,"generation":3,"applied":["histmersion.personal.list-limit"],"restartOnly":[],""" +
            """"rebuilt":["personal.list-limit"],"plugins":[],"draining":[],"errors":[],"warnings":[],"file":null}"""
        )
      ),
      Some(
        "reloaded: generation 3, published true\napplied: histmersion.personal.list-limit\nrestart for: nothing\n" +
          "rebuilt: personal.list-limit"
      )
    )

  test("a library answer renders as master's: get prints the view's text, citekeys a list"):
    assertEquals(
      shown(rendering.markdown(LibraryOperations.command(LibraryOperations.ShowView), 200, "# The Walls\n\n_1990_")),
      Some("# The Walls\n\n_1990_")
    )
    assertEquals(
      shown(
        rendering.markdown(
          LibraryOperations.command(LibraryOperations.Citekeys),
          200,
          """["zqalpha1990_tell","zqbeta2001_cove"]"""
        )
      ),
      Some("- `zqalpha1990_tell`\n- `zqbeta2001_cove`")
    )

  test("a refusal, an unreadable answer and an unknown command are not rendered"):
    val version = InstanceOperations.command(InstanceOperations.Version)
    assertEquals(rendering.markdown(version, 200, "not json"), None)
    assertEquals(
      rendering.markdown(version, 403, """{"outcome":"Refused","problems":[{"group":"g","case":"c","text":"t"}]}"""),
      None
    )
    val unnamed = Command(
      words = Vector.empty,
      summary = version.summary,
      permission = version.permission,
      method = version.method,
      path = version.path,
      parameters = version.parameters,
      body = version.body
    )
    assertEquals(rendering.markdown(unnamed, 200, """{"name":"Histmersion","version":"next"}"""), None)
