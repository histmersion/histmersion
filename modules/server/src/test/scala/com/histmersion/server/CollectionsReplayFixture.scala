package com.histmersion
package server

import config.plugins.PluginsConfig
import config.settings.Layers
import domain.kernel.entity.IdSource
import kernel.boundary.text.Show.shown
import util.http.{Http, Response, Status}
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{Guarded, PluginLog}
import util.process.{Argument, ExitCode, Processes, Ran, Tool}
import util.storage.{Content, Root}

import munit.Assertions.*

import java.net.URI
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

final class CollectionsReplayFixture(library: Root):
  val requests: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
  val commands: AtomicReference[Vector[Vector[Argument]]] = AtomicReference(Vector.empty)
  def reference: String = LibraryOracleServer.bundled + s"""
    |histmersion.plugins.calibre.library-path = "${library.shown}"
    |histmersion.plugins.calibre.write-back = true
    |""".stripMargin

  def http: Http = Http.scripted { request =>
    val uri = URI.create(request.url.shown)
    val _ = requests.updateAndGet(_ :+ request.url.shown)
    val body = Option(uri.getPath) match
      case Some("/advancedsearch.php") =>
        Content.utf8("""{"response":{"docs":[{"identifier":"zqbook"},{"identifier":"zqlent"}]}}""")
      case Some("/metadata/zqbook") =>
        Content.utf8(
          """{"metadata":{"title":"A Zq book","creator":"Ivy Zqbook","date":"1911","publisher":"Zq Press","description":"About Zqland."},"files":[{"name":"zqbook.pdf","format":"Text PDF","size":"12324"}]}"""
        )
      case Some("/metadata/zqlent") =>
        Content.utf8(
          """{"metadata":{"title":"Lent Zq","access-restricted-item":"true"},"files":[{"name":"zqlent.pdf","format":"Text PDF","size":"12324"}]}"""
        )
      case Some("/download/zqbook/zqbook.pdf") => CollectionsReplayFixture.pdf
      case Some(other)                         => fail(s"unexpected fixture HTTP request: $other")
      case None                                => fail("fixture HTTP request has no path")
    Right(Response(Status(200), Vector.empty, body))
  }

  def plugins: PluginSet =
    val layers =
      Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problems => fail(problems.toString), identity)
    val processes = Processes.scripted { (tool, arguments) =>
      assertEquals(tool, Tool("calibredb"))
      assertEquals(arguments.headOption, Some(Argument("list")))
      val _ = commands.updateAndGet(_ :+ arguments)
      Right(Ran(ExitCode.Success, Content.utf8(CollectionsReplayFixture.books)))
    }
    val guarded = Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none)
    PluginHost(
      guarded,
      PluginLog(_, PluginBoot.Logged),
      http,
      processes,
      IdSource.counting(TestComposition.clock.instant())
    ).generation(
      guarded.discover(getClass.getClassLoader),
      PluginsConfig.of(layers.resolved, Map.empty),
      PluginSet.empty,
      PluginSet.Rebuild.Everything
    )

object CollectionsReplayFixture:
  def pdf: Content = AcquireReplayFixture.pdf("zqbook")
  def books: String =
    """[{"id":1,"title":"Bronze Age tin and its trade","authors":"Sharon R. Stocker","pubdate":"2019-01-01","publisher":"Hesperia","tags":["tin"],"identifiers":{"doi":"10.1/zzcal.1"},"formats":["Author 1/Book 1 (1)/Book 1.pdf"]},{"id":6,"title":"Bronze Age warfare","authors":"Robert Drews","pubdate":"1993-01-01","tags":[],"identifiers":{},"formats":["Author 6/Book 6 (6)/Book 6.epub"]}]"""
