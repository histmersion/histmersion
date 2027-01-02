package com.histmersion
package server

import api.kernel.SessionToken
import api.kernel.Html.html
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryState}
import domain.library.page.SourcePage
import domain.library.sources.Source
import kernel.{Newtype, Secret}
import util.identity.Record
import util.runtime.Scope
import util.settings.{Access, Roles}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.model.HeaderNames
import sttp.tapir.server.netty.sync.NettySyncServer

import java.net.URLDecoder
import java.time.{Instant, LocalDate}

final class ServerPagesSuite extends FunSuite:
  import ServerPagesSuite.*

  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def asked(paths: Vector[String], trustedAs: Roles.Name): Vector[Answered] =
    val test = TestResearchComposition.Boot(
      reference,
      trusted = Vector.empty,
      trustedAs = trustedAs,
      keyed = TestUtilComposition.Keyed(Vector(loopback), Some(Secret(Access.Written("sesame"))))
    )
    test.library.set(
      LibraryState(
        sources = Map(tell.citekey -> tell),
        renamed = Map(Citekey("zqalpha1989_tell") -> tell.citekey),
        bodies = Map.empty,
        scans = Map.empty,
        edges = Vector.empty,
        unresolved = Vector.empty,
        findings = Vector.empty
      )
    )
    val composition = test.composition
    Scope.supervisedWith(composition) {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lendingWith(composition)(server.addEndpoints(composition.pages.endpoints).start())
      val backend = DefaultSyncBackend()
      try
        paths.map { path =>
          val answer = basicRequest
            .get(uri"http://127.0.0.1:${binding.port}".withWholePath(path.takeWhile(_ != '?')).withParams(query(path)))
            .header(HeaderNames.Authorization, "Bearer sesame")
            .followRedirects(false)
            .send(backend)
          Answered(
            answer.code.code,
            location = answer.header(HeaderNames.Location),
            policy = answer.header(WebPage.policyHeader),
            answer.body.fold(identity, identity),
            cookie = answer.header(HeaderNames.SetCookie),
            cache = answer.header(HeaderNames.CacheControl)
          )
        }
      finally backend.close()
    }

  private def query(path: String): Map[String, String] =
    path
      .dropWhile(_ != '?')
      .drop(1)
      .split('&')
      .toVector
      .filter(_.nonEmpty)
      .map(pair => pair.takeWhile(_ != '=') -> URLDecoder.decode(pair.dropWhile(_ != '=').drop(1), "UTF-8"))
      .toMap

  test("a source's page is served in its shell, under the pages' policy; a fragment is the page alone"):
    val found =
      asked(Vector("/source/zqalpha1990_tell", "/source/zqalpha1990_tell?fragment=true"), TestResearchDefaults.owner)
    val (page, fragment) = (found(0), found(1))
    assertEquals((page.status, page.policy, page.cache), (200, Some(WebPage.policy), Some("no-store")))
    assert(page.cookie.exists(_.contains("HttpOnly")), page.toString)
    assert(page.body.contains(s"<meta name=\"${SessionToken.meta}\" content=\""), page.body)
    assert(
      served(page.body).startsWith(
        "<!doctype html><html lang=\"en\" data-theme=\"system\"><head><meta charset=\"utf-8\">\n<meta name=\"viewport\" " +
          "content=\"width=device-width,initial-scale=1\"><title>The walls of Zqtell · Histmersion</title>\n" +
          "<link rel=\"stylesheet\" href=\"/web/style.css?v=0123456789abcdef0123456789abcdef\"></head>" +
          "<body class=\"article-page\" data-page=\"source\">\n<div class=\"nav\"><a href=\"/\">← Histmersion</a></div>\n" +
          "<main id=\"page-content\"><h1>The walls of Zqtell</h1>"
      ),
      page.body
    )
    assert(
      page.body.endsWith(
        "</main>\n<script src=\"/web/main.js?v=0123456789abcdef0123456789abcdef\"></script>\n</body></html>"
      ),
      page.body
    )
    assertEquals((fragment.status, fragment.cookie), (200, None))
    assert(fragment.body.startsWith("<h1>The walls of Zqtell</h1>"), fragment.body)
    assert(!fragment.body.contains(SessionToken.meta), fragment.body)

  test("a former citekey moves, its address keeping what was asked; an unknown or malformed one is not found"):
    val found = asked(
      Vector(
        "/source/zqalpha1989_tell?full=true&q=sea%20%26%20x",
        "/source/zqnone1999_x",
        "/source/Not One",
        "/source/zqnone1999_x?fragment=true"
      ),
      TestResearchDefaults.owner
    )
    val (moved, missing, malformed, bare) = (found(0), found(1), found(2), found(3))
    assertEquals(
      (moved.status, moved.location, moved.body),
      (
        301,
        Some("/source/zqalpha1990_tell?full=true&q=sea+%26+x"),
        """<p>Moved to <a href="/source/zqalpha1990_tell?full=true&amp;q=sea+%26+x">zqalpha1990_tell</a>.</p>"""
      )
    )
    assertEquals(missing.status, 404)
    assert(missing.body.contains("<title>Not found · Histmersion</title>"), missing.body)
    assert(missing.body.contains("<main id=\"page-content\"><p>No source <code>zqnone1999_x</code>.</p></main>"))
    assertEquals((malformed.status, malformed.body.contains("<code>Not One</code>")), (404, true))
    assertEquals((bare.status, bare.body), (404, "<p>No source <code>zqnone1999_x</code>.</p>"))

  test("a caller without library.read is refused the page"):
    val refused = asked(Vector("/source/zqalpha1990_tell"), TestResearchDefaults.reader)(0)
    assertEquals(refused.status, 403)
    assert(refused.body.contains("<title>Not shown · Histmersion</title>"), refused.body)
    assert(!refused.body.contains("Zqtell"), refused.body)

  test("the shell is master's page shell less its theme script and favicon, stylesheet and page script versioned"):
    val token = SessionToken.read("t0k3n").getOrElse(fail("no token"))
    val shell = (session: Option[SessionToken]) =>
      ServerPages
        .framed(
          "A & <b>",
          html"<p>x</p>",
          SourcePage.Shell.Page,
          ServerPages.Frame(TestResearchDefaults.build, session, PageTheme.System)
        )
        .markup
    assertEquals(
      shell(None),
      "<!doctype html><html lang=\"en\" data-theme=\"system\"><head><meta charset=\"utf-8\">\n<meta name=\"viewport\" " +
        "content=\"width=device-width,initial-scale=1\"><title>A &amp; &lt;b&gt; · Histmersion</title>\n" +
        "<link rel=\"stylesheet\" href=\"/web/style.css?v=0123456789abcdef0123456789abcdef\"></head>" +
        "<body class=\"article-page\" data-page=\"source\">\n<div class=\"nav\"><a href=\"/\">← Histmersion</a></div>\n" +
        "<main id=\"page-content\"><p>x</p></main>\n" +
        "<script src=\"/web/main.js?v=0123456789abcdef0123456789abcdef\"></script>\n</body></html>"
    )
    assertEquals(
      shell(Some(token)),
      shell(None).replace(
        "<link rel=\"stylesheet\"",
        s"<meta name=\"${SessionToken.meta}\" content=\"t0k3n\"><link rel=\"stylesheet\""
      )
    )
    assertEquals(served(shell(Some(token))), shell(None))
    assertEquals(
      ServerPages
        .framed(
          "x",
          html"<p>x</p>",
          SourcePage.Shell.Fragment,
          ServerPages.Frame(TestResearchDefaults.build, Some(token), PageTheme.System)
        )
        .markup,
      "<p>x</p>"
    )

  test("a reading page carries the chosen theme, so it follows the toggle as the app does"):
    val dark = ServerPages
      .framed(
        "x",
        html"<p>x</p>",
        SourcePage.Shell.Page,
        ServerPages.Frame(TestResearchDefaults.build, None, PageTheme.Dark)
      )
      .markup
    assert(dark.startsWith("<!doctype html><html lang=\"en\" data-theme=\"dark\">"), dark)

object ServerPagesSuite:
  def served(page: String): String = page.replaceAll(s"""<meta name="${SessionToken.meta}" content="[^"]*">""", "")

  final case class Answered(
      status: Int,
      location: Option[String],
      policy: Option[String],
      body: String,
      cookie: Option[String] = None,
      cache: Option[String] = None
  )

  object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  object Day extends Newtype[LocalDate, Pure]:
    def of(text: String): T = carry(LocalDate.parse(text))

  def tell: Source = Source(
    citekey = Citekey("zqalpha1990_tell"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    title = Source.Title("The walls of Zqtell"),
    authors = Vector(Source.Author("Ann Zqalpha")),
    doi = None,
    year = Some(Year(1990L)),
    venue = None,
    status = Source.Status.Contested,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = Some(Source.Summary("Zqtell's walls fell twice.")),
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.lift.carried(Day.of("2026-11-30")),
    updated = Source.Time.lift.carried(Moment.at("2026-12-01T10:15:30Z")),
    creator = Creator.Unattributed(Creator.Surface.Rest),
    origin = TestResearchDefaults.origin
  )
