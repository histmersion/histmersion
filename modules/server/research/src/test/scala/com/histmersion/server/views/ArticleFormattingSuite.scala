package com.histmersion
package server.views

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.library.formatting.{Format, FormatWording, MarkdownParser}
import domain.research.articles.{Article, ArticleService, FormattingService, ResearchState, Slug}
import kernel.boundary.text.Show.shown
import server.{OracleAnswer, ResearchOracle, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.identity.{Origin, Record}
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Instant, ZoneOffset}

final class ArticleFormattingSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC)

  private def messy: Article =
    Article(
      slug = Slug("zr_messy"),
      uid = Id.v7[Record](clock.instant(), Id.Random(high = 4L, low = 1L)),
      title = Article.Title("Messy"),
      kind = Article.Kind.Concept,
      body = Article.Body(
        "## Overview\n\nA list:\n* one [[zralpha1990_walls]]\n* two\n\n\n\nEnd \\[\\[zralpha1990_walls\\]\\].   \n"
      ),
      summary = None,
      tags = Vector.empty,
      regions = Vector.empty,
      period = None,
      filter = None,
      reasons = Map.empty,
      creator = Creator.unrecorded,
      origin = Id.v7[Origin](clock.instant(), Id.Random(high = 4L, low = 40L)),
      created = None,
      updated = Article.Time.of(clock)
    )

  private def research: ResearchState =
    ResearchState(
      articles = Map(messy.slug -> messy),
      aliases = Map(Slug("zr_untidy") -> messy.slug),
      links = Set(Article.Link(messy.slug, Article.Link.Kind.Source, Article.Target("zralpha1990_walls"))),
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )

  private def served[A](role: Roles.Name, state: SharedState[ResearchState])(
      work: ((Method, String) => String) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector(loopback),
        role,
        articles = ArticleService.InMemory(state)
      )
      .composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path) =>
          val body = if path.startsWith("/api/sources/") then
            """{"title":"The Walls of Zrtown","authors":["Zrauthor, Ann","Zrwriter, Bo"],"year":1990,"status":"current"}"""
          else ""
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .body(body)
            .send(client)
          OracleAnswer(Map.empty).of(response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def answer(heading: String): String =
    ResearchOracle.ledger
      .find(entry => entry.block.file == "articles" && entry.block.heading == heading)
      .getOrElse(fail(s"no oracle step $heading"))
      .block
      .body

  test("the in-memory twin answers master's lint, repair and lint after for the escaped link, and keeps the version"):
    val state = SharedState(research)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/sources/zralpha1990_walls").startsWith("200 "))
      assertNoDiff(send(Method.GET, "/api/articles/zr_messy/lint"), answer("== lint messy"))
      assertNoDiff(send(Method.POST, "/api/articles/zr_untidy/lint/fix"), answer("== lint/fix messy"))
      assertNoDiff(send(Method.GET, "/api/articles/zr_messy/lint"), answer("== lint messy after"))
      assertNoDiff(
        send(Method.POST, "/api/articles/zr_messy/lint/fix"),
        answer("== lint messy after")
      )
    }
    val kept = state.get()
    assertEquals(
      kept.versions.map(_.version).map(version => (version.slug, version.body, version.summary)),
      Vector((messy.slug, messy.body, None))
    )
    assertEquals(
      kept.articles.get(messy.slug).map(_.body),
      Some(
        Article.Body(
          "## Overview\n\nA list:\n* one [[zralpha1990_walls]]\n* two\n\n\n\nEnd [[zralpha1990_walls]].   \n"
        )
      )
    )
    assertEquals(
      kept.links.filter(_.from == messy.slug),
      Set(Article.Link(messy.slug, Article.Link.Kind.Source, Article.Target("zralpha1990_walls")))
    )

  test("lint needs research.read and the repair research.write; a reader of the research may not repair"):
    val state = SharedState(research)
    served(TestResearchDefaults.reader, state) { send =>
      assert(send(Method.GET, "/api/articles/zr_messy/lint").startsWith("403 "))
      assert(send(Method.POST, "/api/articles/zr_messy/lint/fix").startsWith("403 "))
    }
    served(TestResearchDefaults.researcher, state) { send =>
      assert(send(Method.GET, "/api/articles/zr_messy/lint").startsWith("200 "))
      assert(send(Method.POST, "/api/articles/zr_messy/lint/fix").startsWith("403 "))
    }
    assertEquals(state.get(), research)

  test("an unknown article is not found and a malformed slug is refused, by outcome"):
    served(TestResearchDefaults.owner, SharedState(research)) { send =>
      val missing = send(Method.GET, "/api/articles/zr_nothing/lint")
      assert(missing.startsWith("404 ") && missing.contains("\"Missing\""), missing)
      val unfixed = send(Method.POST, "/api/articles/zr_nothing/lint/fix")
      assert(unfixed.startsWith("404 ") && unfixed.contains("\"Missing\""), unfixed)
      val malformed = send(Method.GET, "/api/articles/bad%20slug!/lint")
      assert(malformed.startsWith("400 ") && malformed.contains("\"Malformed\""), malformed)
    }

  test("the strict gate's refusal of a body and its summary reads as master's sentence"):
    val articles = ArticleService.InMemory(SharedState(ResearchState.empty))
    val composition =
      TestResearchComposition.Boot("histmersion { server { port = 8000 } }", Vector.empty, TestResearchDefaults.owner)
    val formatting = FormattingService.InMemory(
      FormattingService.Site(articles, composition.composition.sources, MarkdownParser.tables, clock)
    )
    val refused = formatting.strict(Article.Body("<div> never closed\n"), Some(Article.Summary("<div> never closed")))
    val sentences = refused.left.map(_.toVector.collect { case problem: Format.Refused =>
      FormatWording.refused(problem).shown
    })
    val master = readFromString(answer("== put refused: strict, a formatting error").drop(4))(using
      JsonCodec.jsonValueCodec
    ).asObject
      .flatMap(_("problems"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
    assertEquals(sentences, Left(master.toVector))
    assertEquals(formatting.strict(Article.Body("A clean [[zr_walls]] body.\n"), None), Right(()))
