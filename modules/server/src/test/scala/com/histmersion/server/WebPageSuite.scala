package com.histmersion
package server

import api.kernel.BuildId
import config.settings.Ui
import util.runtime.{Live, Scope}
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.model.HeaderNames
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.atomic.AtomicReference

final class WebPageSuite extends FunSuite:
  private def served(paths: Vector[String]): Vector[(String, Int, Option[String], Option[String])] =
    val page = WebPage(
      """<html><script src="/web/main.js?v={{build}}"></script></html>""",
      classOf[WebPage].getClassLoader,
      TestComposition.build,
      WebPageSuite.authentication,
      WebPageSuite.tiles,
      Live.fixed(PageTheme.System)
    )
    Scope.supervised {
      val binding =
        summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(page.endpoints).start())
      val backend = DefaultSyncBackend()
      try
        paths.map { path =>
          val answer = basicRequest
            .get(uri"http://127.0.0.1:${binding.port}".withWholePath(path))
            .header(HeaderNames.Accept, if path.endsWith(".json") then "application/json" else "*/*")
            .send(backend)
          (
            path,
            answer.code.code,
            answer.header(HeaderNames.ContentType),
            answer.header(WebPage.policyHeader)
          )
        }
      finally backend.close()
    }

  test("every page's path answers the page with its policy; the assets answer with their types; nothing else does"):
    val html = Some("text/html; charset=UTF-8")
    val policy = Some(WebPage.mapPolicy(WebPageSuite.tiles))
    assertEquals(
      served(Vector("/", "/explore", "/setup", "/library/doi", "/research/goals", "/settings/about")),
      Vector("/", "/explore", "/setup", "/library/doi", "/research/goals", "/settings/about").map(path =>
        (path, 200, html, policy)
      )
    )
    assertEquals(
      served(Vector("/web/main.js", "/web/style.css", "/web/styles/readable.json")).map((path, code, kind, _) =>
        (path, code, kind)
      ),
      Vector(
        ("/web/main.js", 200, Some("text/javascript; charset=utf-8")),
        ("/web/style.css", 200, Some("text/css; charset=utf-8")),
        ("/web/styles/readable.json", 200, Some("application/json"))
      )
    )

  test("a served script answers with the page's policy, so the map's worker it starts may fetch the base map's tiles"):
    assertEquals(
      served(Vector("/web/main.js")).map((path, code, _, policy) => (path, code, policy)),
      Vector(("/web/main.js", 200, Some(WebPage.mapPolicy(WebPageSuite.tiles))))
    )
    assert(WebPage.mapPolicy(WebPageSuite.tiles).contains("connect-src 'self'"))
    assert(!WebPage.mapPolicy(WebPageSuite.tiles).contains("sandbox"))
    assertEquals(
      served(Vector("/nowhere", "/web/nope.js", "/api/version")).map((path, code, _, _) => (path, code)),
      Vector(("/nowhere", 404), ("/web/nope.js", 404), ("/api/version", 404))
    )

  test("an asset path names a resource under web/, and never climbs out of it"):
    assertEquals(WebPage.resource(List("main.js")), Some("web/main.js"))
    assertEquals(WebPage.resource(List("styles", "readable.json")), Some("web/styles/readable.json"))
    assertEquals(WebPage.resource(List("..", "reference.conf")), None)
    assertEquals(WebPage.resource(List("styles", ".", "a.json")), None)
    assertEquals(WebPage.resource(List("c:", "a.js")), None)
    assertEquals(WebPage.resource(List("a\\b.js")), None)
    assertEquals(WebPage.resource(Nil), None)

  test("item pages serve the web shell with the same policy; incomplete and extra paths do not"):
    val items = Vector("/place/pleiades:658512", "/event/vesuvius-79", "/job/job-id", "/research/activity/problems")
    assertEquals(
      served(items),
      items.map(path => (path, 200, Some("text/html; charset=UTF-8"), Some(WebPage.mapPolicy(WebPageSuite.tiles))))
    )
    val unknown = Vector("/place", "/event", "/job", "/place/a/b", "/event/a/b", "/job/a/b")
    assertEquals(served(unknown).map((path, code, _, _) => (path, code)), unknown.map(_ -> 404))

  test("an asset is served with the type its extension names"):
    assertEquals(WebPage.contentType("web/main.js"), "text/javascript; charset=utf-8")
    assertEquals(WebPage.contentType("web/style.css"), "text/css; charset=utf-8")
    assertEquals(WebPage.contentType("web/fonts/a.woff2"), "font/woff2")
    assertEquals(WebPage.contentType("web/LICENSE"), "application/octet-stream")

  test("the page's policy admits the configured tile servers and nothing else remote"):
    assertEquals(
      WebPage.TileOrigins.of("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png").origins,
      Vector("https://a.tile.openstreetmap.org", "https://b.tile.openstreetmap.org", "https://c.tile.openstreetmap.org")
    )
    assertEquals(
      WebPage.TileOrigins.of("HTTP://Tiles.Example:8080/{z}/{x}/{y}").origins,
      Vector("http://tiles.example:8080")
    )
    assertEquals(WebPage.TileOrigins.of("/api/basemap/vector/{z}/{x}/{y}").origins, Vector.empty)
    assertEquals(
      WebPage.TileOrigins.of("https://tiles.example/{z}/{x}/{y}", "https://tiles.example/hot/{z}/{x}/{y}").origins,
      Vector("https://tiles.example")
    )
    assertEquals(WebPage.TileOrigins.of("https://evil.example; script-src *").origins, Vector.empty)
    assertEquals(WebPage.TileOrigins.of("javascript:alert(1)").origins, Vector.empty)
    assert(WebPage.mapPolicy(WebPageSuite.tiles).contains("connect-src 'self' https://a.tile.openstreetmap.org"))
    assert(!WebPage.mapPolicy(WebPageSuite.tiles).contains("script-src"))

  test("the page, its boot script, its script, its stylesheet and its icon are on the server's class path"):
    val loader = classOf[WebPage].getClassLoader
    Vector(
      WebPage.indexResource,
      "web/boot.js",
      "web/main.js",
      "web/style.css",
      "web/favicon.svg",
      WebPage.buildResource
    ).foreach(name => assert(Option(loader.getResource(name)).isDefined, s"$name is missing"))

  test("the page names its icon, served from its own origin as an svg"):
    val loader = classOf[WebPage].getClassLoader
    val stream = loader.getResourceAsStream(WebPage.indexResource)
    val index =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    assert(index.contains("""<link rel="icon" type="image/svg+xml" href="/web/favicon.svg" />"""), index)
    assertEquals(WebPage.contentType("web/favicon.svg"), "image/svg+xml")
    assertEquals(WebPage.resource(List("favicon.svg")), Some("web/favicon.svg"))

  test("the build wrote its id, and the page names its script by it"):
    val loader = classOf[WebPage].getClassLoader
    val stream = loader.getResourceAsStream(WebPage.buildResource)
    val written =
      try String(stream.readAllBytes(), "UTF-8").trim
      finally stream.close()
    assert(BuildId.read(written).isDefined, written)
    val page = WebPage(
      """<script src="/web/main.js?v={{build}}">""",
      loader,
      TestComposition.build,
      WebPageSuite.authentication,
      WebPageSuite.tiles,
      Live.fixed(PageTheme.System)
    )
    val body = Scope.supervised {
      val binding =
        summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(page.endpoints).start())
      val backend = DefaultSyncBackend()
      try basicRequest.get(uri"http://127.0.0.1:${binding.port}/").send(backend).body
      finally backend.close()
    }
    assertEquals(body, Right("""<script src="/web/main.js?v=0123456789abcdef0123456789abcdef">"""))

  test("the index and item pages set no session for an unadmitted request and forbid caching"):
    val page = WebPage(
      """<meta content="{{session}}">""",
      classOf[WebPage].getClassLoader,
      TestComposition.build,
      WebPageSuite.authentication,
      WebPageSuite.tiles,
      Live.fixed(PageTheme.System)
    )
    val answers = Scope.supervised {
      val binding =
        summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(page.endpoints).start())
      val backend = DefaultSyncBackend()
      try
        Vector("/", "/place/pleiades:658512", "/event/vesuvius-79", "/job/job-id").map(path =>
          basicRequest.get(uri"http://127.0.0.1:${binding.port}".withWholePath(path)).send(backend)
        )
      finally backend.close()
    }
    answers.foreach { answer =>
      assertEquals(answer.code.code, 200)
      assertEquals(answer.body, Right("""<meta content="">"""))
      assertEquals(answer.header(HeaderNames.SetCookie), None)
      assertEquals(answer.header(HeaderNames.CacheControl), Some("no-store"))
      assertEquals(answer.header(WebPage.policyHeader), Some(WebPage.mapPolicy(WebPageSuite.tiles)))
    }

  test("the page carries the theme setting as it is at each request, so a reload needs no restart"):
    val held = AtomicReference(PageTheme.System)
    val live = new Live[PageTheme]:
      def current: PageTheme = held.get()
    val page = WebPage(
      """<html data-theme="{{theme}}">""",
      classOf[WebPage].getClassLoader,
      TestComposition.build,
      WebPageSuite.authentication,
      WebPageSuite.tiles,
      live
    )
    val bodies = Scope.supervised {
      val binding =
        summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(page.endpoints).start())
      val backend = DefaultSyncBackend()
      try
        Vector(PageTheme.System, PageTheme.Dark, PageTheme.Light).map { theme =>
          held.set(theme)
          basicRequest.get(uri"http://127.0.0.1:${binding.port}/explore").send(backend).body
        }
      finally backend.close()
    }
    assertEquals(
      bodies,
      Vector("system", "dark", "light").map(word => Right(s"""<html data-theme="$word">"""))
    )

  test("a theme setting reads as one of the three the page knows, anything else as the system's"):
    assertEquals(PageTheme.of(Ui.Theme("dark")), PageTheme.Dark)
    assertEquals(PageTheme.of(Ui.Theme(" Light ")), PageTheme.Light)
    assertEquals(PageTheme.of(Ui.Theme("system")), PageTheme.System)
    assertEquals(PageTheme.of(Ui.Theme("\"><script>")), PageTheme.System)

object WebPageSuite:
  def tiles: WebPage.TileOrigins = WebPage.TileOrigins.of("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png")

  def authentication: ServerAuthentication =
    ServerAuthentication(
      Access(
        trusted = Vector.empty,
        authenticated = Vector.empty,
        refused = Vector.empty,
        proxies = Vector.empty,
        hosts = Vector.empty,
        origins = Vector.empty,
        key = None,
        delegate = None
      ),
      TestComposition.sessions
    )
