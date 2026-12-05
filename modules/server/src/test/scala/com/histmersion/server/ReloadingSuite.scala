package com.histmersion.server

import com.histmersion.config.settings.Layers
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.util.runtime.{Graph, Live, Plan}
import com.histmersion.util.settings.{Page, Reload, Setting, SettingsFile}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class ReloadingSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  personal {
      |    # How many a list shows.
      |    list-limit = 200
      |    list-limit = ${?HISTMERSION_PERSONAL_LIST_LIMIT}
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

  private def reloading(file: SettingsFile): (Reloading, Live[Paging.Size]) =
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problem => fail(problem.toString), identity)
    val graph = Graph(layers, TestComposition.clock)
    val limit = Composition.listLimit(graph).fold(problems => fail(problems.toString), identity)
    (Reloading(graph, file, Reload.Drain(0L)), limit)

  test("a reload rebuilds the nodes whose keys the file changed, and the live value follows"):
    val written = AtomicReference(Option.empty[Page.File.Text])
    val (reloader, limit) = reloading(SettingsFile.InMemory(written))
    assertEquals(limit.current, Paging.Size(200))
    written.set(Some(text("histmersion.personal.list-limit = 5")))
    assertEquals(reloader.reload().map(_.rebuilt), Right(Vector(Plan.Name("personal.list-limit"))))
    assertEquals(limit.current, Paging.Size(5))
    written.set(Some(text("histmersion.personal.list-limit = 5\nhistmersion.ui.title = Mine")))
    assertEquals(reloader.reload().map(_.rebuilt), Right(Vector.empty))
    assertEquals(limit.current, Paging.Size(5))

  test("a file whose value a node refuses changes nothing, and says which setting"):
    val written = AtomicReference(Option.empty[Page.File.Text])
    val (reloader, limit) = reloading(SettingsFile.InMemory(written))
    written.set(Some(text("histmersion.personal.list-limit = 0")))
    assertEquals(
      reloader.reload().left.map(_.toVector),
      Left(Vector(Setting.Problem.Malformed(Setting.Key("histmersion.personal.list-limit"))))
    )
    assertEquals(limit.current, Paging.Size(200))
    written.set(None)
    assertEquals(reloader.reload().map(_.rebuilt), Right(Vector.empty))
