package com.histmersion
package cli.rendering

import api.data.credits.CreditOperations
import api.data.storage.StorageOperations
import api.kernel.Markdown
import api.kernel.operation.Command
import api.library.LibraryOperations
import api.personal.PersonalOperations
import api.settings.SettingsOperations
import api.settings.instance.InstanceOperations
import cli.CatalogueRendering
import cli.kernel.Invocation
import kernel.boundary.cli.NewtypeCli.spelled

import munit.FunSuite

final class CatalogueRenderingSuite extends FunSuite:
  private val rendering = CatalogueRendering.every

  private def plain(command: Command): Invocation =
    Invocation(command = command, captures = Vector.empty, query = Vector.empty, body = None)

  private def shown(markdown: Option[Markdown]): Option[String] = markdown.map(_.spelled)

  test("an instance answer renders as master's lines"):
    assertEquals(
      shown(
        rendering.markdown(
          plain(InstanceOperations.command(InstanceOperations.Version)),
          200,
          """{"name":"Histmersion","version":"next"}"""
        )
      ),
      Some("server Histmersion next")
    )
    assertEquals(
      shown(
        rendering.markdown(
          plain(InstanceOperations.command(InstanceOperations.Health)),
          200,
          """{"status":"degraded","db":"ok","schemaVersion":"116","converter":null,"warnings":["slow disk"]}"""
        )
      ),
      Some("degraded · db ok · schema 116\nwarning: slow disk")
    )
    assertEquals(
      shown(
        rendering.markdown(
          plain(InstanceOperations.command(InstanceOperations.Session)),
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
          plain(SettingsOperations.command(SettingsOperations.Reload)),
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

  test("the discovered data credits command renders its server answer as Markdown"):
    val answer = """{"values":[{"name":"Dataset","usedFor":"Physical names","licence":"Attribution",""" +
      """"licenceUrl":null,"credit":"The contributor","url":"source","onMap":true}]}"""
    val rendered = shown(rendering.markdown(plain(CreditOperations.command(CreditOperations.List)), 200, answer))
      .getOrElse(fail("the CLI did not render dataset credits"))
    assert(rendered.contains("[Dataset](source)"))
    assert(rendered.contains("Physical names"))
    assert(rendered.contains("Attribution"))
    assert(rendered.contains("The contributor"))

  test("the discovered data storage command renders sizes, cache details and volume information"):
    val answer = """{"entries":[{"key":"basemap","label":"Terrain cache","group":"caches","path":"cache/basemap",""" +
      """"bytes":2000,"files":1,"exists":true,"partial":false,"within":null,"detail":"map cache 2.0 kB",""" +
      """"shrink":"histmersion basemap rm","volume":"disk","host":"server"}],""" +
      """"volumes":[{"id":"disk","totalBytes":2000,"freeBytes":1000}],"problems":[]}"""
    val rendered = shown(rendering.markdown(plain(StorageOperations.command(StorageOperations.Read)), 200, answer))
      .getOrElse(fail("the CLI did not render storage"))
    assert(rendered.contains("Terrain cache"))
    assert(rendered.contains("map cache 2.0 kB"))
    assert(rendered.contains("1.0 kB free of 2.0 kB"))

  private def note: String =
    """{"id":"0190a2b4-0000-7000-8000-000000000002","target":{"kind":"period","from":-1600,"to":-1200},""" +
      """"text":"more","title":"Late Bronze","createdAt":"2026-12-05T10:15:30Z",""" +
      """"updatedAt":"2026-12-05T11:00:00Z"}"""

  private def showNote(captures: Vector[String]): Invocation =
    Invocation(
      command = PersonalOperations.command(PersonalOperations.ShowNote),
      captures = captures,
      query = Vector.empty,
      body = None
    )

  private def listNotes(query: Vector[(String, String)]): Invocation =
    Invocation(
      command = PersonalOperations.command(PersonalOperations.Notes),
      captures = Vector.empty,
      query = query,
      body = None
    )

  test("an answer renders with what the command was asked, read as the operation's input"):
    assertEquals(
      shown(rendering.markdown(showNote(Vector("0190a2b4-0000-7000-8000-000000000002")), 200, note))
        .map(_.linesIterator.next()),
      Some("## Note on Late Bronze")
    )
    assert(rendering.markdown(listNotes(Vector("kind" -> "period", "limit" -> "5")), 200, s"[$note]").isDefined)

  test("an answer whose asked input cannot be read is not rendered"):
    assertEquals(rendering.markdown(showNote(Vector.empty), 200, note), None)
    assertEquals(rendering.markdown(showNote(Vector("not-a-uuid")), 200, note), None)
    assertEquals(rendering.markdown(listNotes(Vector("kind" -> "nowhere")), 200, s"[$note]"), None)

  test("a library answer renders as master's: get prints the view's text, citekeys a list"):
    val view = Invocation(
      command = LibraryOperations.command(LibraryOperations.ShowView),
      captures = Vector("zqalpha1990_tell"),
      query = Vector.empty,
      body = None
    )
    assertEquals(shown(rendering.markdown(view, 200, "# The Walls\n\n_1990_")), Some("# The Walls\n\n_1990_"))
    assertEquals(
      shown(
        rendering.markdown(
          plain(LibraryOperations.command(LibraryOperations.Citekeys)),
          200,
          """["zqalpha1990_tell","zqbeta2001_cove"]"""
        )
      ),
      Some("- `zqalpha1990_tell`\n- `zqbeta2001_cove`")
    )

  test("a refusal, an unreadable answer and an unknown command are not rendered"):
    val version = InstanceOperations.command(InstanceOperations.Version)
    assertEquals(rendering.markdown(plain(version), 200, "not json"), None)
    assertEquals(
      rendering.markdown(
        plain(version),
        403,
        """{"outcome":"Refused","problems":[{"group":"g","case":"c","text":"t"}]}"""
      ),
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
    assertEquals(rendering.markdown(plain(unnamed), 200, """{"name":"Histmersion","version":"next"}"""), None)
