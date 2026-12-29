package com.histmersion
package cli.rendering

import api.automation.worklists.QueueOperations
import api.data.credits.CreditOperations
import api.data.storage.StorageOperations
import api.kernel.Markdown
import api.kernel.operation.{Asked, Command}
import api.library.LibraryOperations
import api.library.acquisition.AcquireOperations
import api.library.search.SearchOperations
import api.library.sources.Source
import api.personal.PersonalOperations
import api.plugins.PluginsOperations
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

  test("identifier ingest is discovered as a write and renders the server's report"):
    val command = AcquireOperations.command(AcquireOperations.Ingest)
    val invocation = Invocation
      .of(Command.Listing(Vector(command)), Vector("ingest", "--body", """{"id":"arxiv:2101.00001"}"""))
      .getOrElse(fail("no ingest command"))
    assertEquals(invocation.command.path.map(_.text.spelled).mkString("/"), "api/acquire/ingest")
    val report =
      """{"assessment":null,"citekey":"zqa_fixture","created":true,"doi":null,"dropIn":"Add the file","edgesAdded":0,"pdf":null,"steps":[],"title":"A preprint"}"""
    val rendered = shown(rendering.markdown(invocation, 200, report)).getOrElse(fail("no ingest rendering"))
    assert(rendered.startsWith("### Ingested `zqa_fixture`"))
    assert(rendered.contains("Add the file"))
    assertEquals(rendering.markdown(invocation, 403, "{}"), None)

  test("a work list renders as Markdown, not as the JSON it arrives in"):
    val command = QueueOperations.command(QueueOperations.ListQueue)
    val invocation = Invocation
      .of(Command.Listing(Vector(command)), Vector("queue", "list", "tasks"))
      .getOrElse(fail("no queue list command"))
    val listing =
      """{"list":"tasks","items":[{"id":3,"list":"tasks","text":"Read the atlas","topic":null,"status":"open",""" +
        """"reason":null,"createdAt":null,"doneAt":null,"goal":null,"createdBy":null,"closedBy":null,"creator":null,""" +
        """"actor":null}],"checks":[],"goals":[],"older":null}"""
    val rendered = shown(rendering.markdown(invocation, 200, listing)).getOrElse(fail("no queue rendering"))
    assert(rendered.contains("Read the atlas"), rendered)
    assert(!rendered.trim.startsWith("{"), rendered)

  test("source formatting commands render reports through the discovered operations"):
    val commands = Vector(
      LibraryOperations.command(LibraryOperations.LintSource),
      LibraryOperations.command(LibraryOperations.FixSourceFormat)
    )
    assertEquals(
      commands.map(_.words.map(_.spelled)),
      Vector(Vector("lint", "source"), Vector("fix", "source", "format"))
    )
    val report = """{"subject":"zqformat2026_notes","issues":[],"fixed":[],"text":null}"""
    commands.foreach { command =>
      val asked = Invocation(command, Vector("zqformat2026_notes"), Vector.empty, None)
      assertEquals(
        shown(rendering.markdown(asked, 200, report)),
        Some("### zqformat2026_notes: no formatting problems")
      )
    }

  test("the source write command decodes the strict option and refuses an invalid value"):
    val command = LibraryOperations.command(LibraryOperations.PutSource)
    def asked(value: String) = Asked(
      captures = Vector("zqformat2026_notes"),
      parameters = Vector("strict" -> value),
      body = Some("""{"title":"Formatting"}""")
    )
    assert(command.parameters.exists(_.name.spelled == "strict"))
    assertEquals(
      asked("true").input(LibraryOperations.operation(LibraryOperations.PutSource)).map(_._3),
      Some(Source.Strict(literal = true))
    )
    assertEquals(asked("invalid").input(LibraryOperations.operation(LibraryOperations.PutSource)), None)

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
    val answer = """{"measuring":false,"measuredAt":"2026-12-18T10:00:00Z","tookMillis":3,"ageSeconds":0,""" +
      """"tables":[{"name":"sources","bytes":4000}],"backups":null,"lowFreeBytes":10000000000,"hints":[],""" +
      """"entries":[{"key":"basemap","label":"Terrain cache","group":"caches","path":"cache/basemap",""" +
      """"bytes":2000,"files":1,"exists":true,"partial":false,"within":null,"detail":"map cache 2.0 kB",""" +
      """"shrink":"histmersion basemap rm","volume":"disk","host":"server"}],""" +
      """"volumes":[{"id":"disk","totalBytes":2000,"freeBytes":1000}],"problems":[]}"""
    val rendered = shown(rendering.markdown(plain(StorageOperations.command(StorageOperations.Read)), 200, answer))
      .getOrElse(fail("the CLI did not render storage"))
    assert(rendered.contains("Terrain cache"))
    assert(rendered.contains("map cache 2.0 kB"))
    assert(rendered.contains("1.0 kB free of 2.0 kB"))
    assert(rendered.contains("largest tables: sources 4.0 kB"))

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

  test("a search answer renders as master's listing: each source, why it matched, its matched findings"):
    val answer =
      """{"total":3,"offset":0,"next":1,"hits":[{"source":{"citekey":"zqalpha1990_tell","title":"The Walls",""" +
        """"year":1990,"status":"current","topics":[],"regions":["Zq_land"],"periodStart":-1700,"periodEnd":-1100,""" +
        """"summary":"A study.","snippet":"the **walls**\nfell","matchedHeading":"Zqtell","doi":null,"authors":[]},""" +
        """"matched":[{"id":"zqalpha1990_tell#0","claim":"walls rose","regionName":"Zqtell","lon":34.6,"lat":40.0,""" +
        """"periodStart":-1520,"periodEnd":-1480,"periodName":null,"tags":[],"why":["period","place: Zqland"],""" +
        """"places":["Zqtell"]}],"why":["title matches 'walls'"]}]}"""
    assertEquals(
      shown(rendering.markdown(plain(SearchOperations.command(SearchOperations.Sources)), 200, answer)),
      Some(
        "### 1 of 3 source(s)\n\n- **zqalpha1990_tell** — The Walls\n  _1990 · current · Zq land · 1700 BCE–1100 BCE_" +
          "\n  why: title matches 'walls'\n  > _Zqtell_ — the **walls** fell\n  A study.\n  matches:" +
          "\n    - walls rose  \n      _Zqtell (40.0, 34.6) · 1520 BCE–1480 BCE · period, place: Zqland_" +
          "\n\n_showing 1–1 of 3 — next: offset=1 — full set: limit=3_"
      )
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

  test("the plugin listing renders the catalogue and gazetteer kinds"):
    assertEquals(
      shown(
        rendering.markdown(
          plain(PluginsOperations.command(PluginsOperations.List)),
          200,
          """{"spiVersion":12,"plugins":[{"id":"fixture","version":"1.0.0","spiVersion":12,"enabled":true,"state":"registered","provides":["event-catalogue:events","gazetteer-source:places"],"errors":[]}],"warnings":[],"notInstalled":[]}"""
        )
      ),
      Some(
        "SPI 12\nplugin set: first-party plugins only (digest e3b0c44298fc…)\n" +
          "fixture: registered · event-catalogue:events, gazetteer-source:places"
      )
    )
    assertEquals(
      shown(
        rendering.markdown(
          plain(PluginsOperations.command(PluginsOperations.List)),
          200,
          """{"spiVersion":12,"plugins":[],"warnings":[],"notInstalled":[{"id":"gone","where":["plugins-order","fetch-chain"]}]}"""
        )
      ),
      Some(
        "SPI 12\nplugin set: first-party plugins only (digest e3b0c44298fc…)\n" +
          "named but not installed:\n- gone: in plugins.order, the acquisition chain"
      )
    )
