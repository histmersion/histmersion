package com.histmersion.server

import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.util.http.Http
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Live}
import com.histmersion.util.settings.{Page, Reload, Restarter, Setting, SettingsFile, SettingsService}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class ReloadingSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    # The port.
      |    port = 8000
      |  }
      |  personal {
      |    # How many a list shows.
      |    list-limit = 200
      |    list-limit = ${?HISTMERSION_PERSONAL_LIST_LIMIT}
      |    # The longest note.
      |    note-length = 50000
      |  }
      |  ui {
      |    # The page's title.
      |    title = "Histmersion"
      |  }
      |}
      |""".stripMargin

  private def text(written: String): Page.File.Text =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(written) match
      case DecodeResult.Value(found) => found
      case other                     => fail(other.toString)

  final private case class Reloaded(reloading: Reloading^, limit: Live[Paging.Size], settings: LayeredSettings):
    def shown(key: Setting.Key): Option[Setting.Value] =
      SettingsService(settings, reloading, Restarter.manual)
        .page(Some(key))(using Granted.SettingsRead(Principal.Anonymous))
        .fold(problems => fail(problems.toString), identity)
        .sections
        .flatMap(_.readings)
        .headOption
        .flatMap(_.effective)

  private def reloading(file: SettingsFile): Reloaded^ =
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problem => fail(problem.toString), identity)
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val limit = Composition.listLimit(graph).fold(problems => fail(problems.toString), identity)
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, file)
    Reloaded(Reloading(graph, settings, Reload.Drain(0L)), limit, settings)

  private def port: Setting.Key = Setting.Key("histmersion.server.port")
  private def listLimit: Setting.Key = Setting.Key("histmersion.personal.list-limit")

  test("a reload rebuilds the nodes whose keys the file changed, and the live value and the page follow"):
    val written = AtomicReference(Option.empty[Page.File.Text])
    val found = reloading(SettingsFile.InMemory(written))
    assertEquals(found.limit.current, Paging.Size(200))
    written.set(Some(text("histmersion.personal.list-limit = 5")))
    val first = found.reloading.reload()
    assertEquals(
      first.result,
      Reload.Result.Published(rebuilt = Vector(Reload.Part("personal.list-limit")), Vector.empty, Vector.empty)
    )
    assertEquals(first.changes, Reload.Changes(applied = Vector(listLimit), restartOnly = Vector.empty))
    assertEquals(first.generation, Reload.Generation(2L))
    assertEquals(found.limit.current, Paging.Size(5))
    assertEquals(found.shown(listLimit), Some(Setting.Value("5")))
    written.set(Some(text("histmersion.personal.list-limit = 5\nhistmersion.ui.title = Mine")))
    assertEquals(found.reloading.reload().result, Reload.Result.Published(Vector.empty, Vector.empty, Vector.empty))
    assertEquals(found.limit.current, Paging.Size(5))

  test("a changed restart-only key is listed, publishes nothing alone and keeps its running value"):
    val written = AtomicReference(Option.empty[Page.File.Text])
    val found = reloading(SettingsFile.InMemory(written))
    written.set(Some(text("histmersion.server.port = 8100")))
    val alone = found.reloading.reload()
    assertEquals(alone.result, Reload.Result.Unchanged)
    assertEquals(alone.changes, Reload.Changes(applied = Vector.empty, restartOnly = Vector(port)))
    assertEquals(alone.generation, Reload.Generation(1L))
    assertEquals(found.shown(port), Some(Setting.Value("8100")))
    written.set(Some(text("histmersion.server.port = 8100\nhistmersion.personal.list-limit = 7")))
    val beside = found.reloading.reload()
    assertEquals(
      beside.changes,
      Reload.Changes(applied = Vector(listLimit), restartOnly = Vector(port))
    )
    assertEquals(found.limit.current, Paging.Size(7))
    written.set(Some(text("histmersion.server.port = 8100\nhistmersion.personal.list-limit = 7")))
    assertEquals(
      found.reloading.reload().changes,
      Reload.Changes(applied = Vector.empty, restartOnly = Vector(port))
    )

  test("a file whose value a node refuses changes nothing running, and says which setting"):
    val written = AtomicReference(Option.empty[Page.File.Text])
    val found = reloading(SettingsFile.InMemory(written))
    written.set(Some(text("histmersion.personal.list-limit = 0")))
    assertEquals(
      found.reloading.reload().result,
      Reload.Result.Refused(NonEmptyVector.one(Setting.Problem.Malformed(listLimit)))
    )
    assertEquals(found.limit.current, Paging.Size(200))
    written.set(None)
    assertEquals(found.reloading.reload().result, Reload.Result.Unchanged)

  test("a file that does not parse is refused before anything is compared"):
    val written = AtomicReference(Option.empty[Page.File.Text])
    val found = reloading(SettingsFile.InMemory(written))
    written.set(Some(text("histmersion.ui.title = {")))
    val refused = found.reloading.reload()
    refused.result match
      case Reload.Result.Refused(_)                                   => ()
      case Reload.Result.Unchanged | Reload.Result.Published(_, _, _) => fail(refused.toString)
    assertEquals(refused.changes, Reload.Changes(Vector.empty, Vector.empty))
