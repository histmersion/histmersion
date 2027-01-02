package com.histmersion
package server.views

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.research.articles.{Article, ArticleService, ResearchState, Slug}
import server.{OracleAnswer, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.identity.{Origin, Record}
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Instant, ZoneOffset}

final class ArticleSourcesSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)

  private def article(slug: Slug, title: Article.Title, index: Int): Article =
    Article(
      slug = slug,
      uid = Id.v7[Record](clock.instant(), Id.Random(high = 3L, low = index.toLong)),
      title = title,
      kind = Article.Kind.Concept,
      body = Article.Body("A reading."),
      summary = None,
      tags = Vector.empty,
      regions = Vector.empty,
      period = None,
      filter = None,
      reasons = Map.empty,
      creator = Creator.unrecorded,
      origin = Id.v7[Origin](clock.instant(), Id.Random(high = 3L, low = 30L)),
      created = None,
      updated = Article.Time.of(clock)
    )

  private def state: ResearchState =
    val written = Vector(
      article(Slug("zr_walls"), Article.Title("The walls of Zrtown"), 1),
      article(Slug("zr_culture"), Article.Title("The Zr culture"), 2),
      article(Slug("zr_messy"), Article.Title("Messy"), 3),
      article(Slug("zrdelta2010_survey"), Article.Title("An article named as a source"), 4)
    )
    ResearchState(
      articles = written.map(found => found.slug -> found).toMap,
      aliases = Map(Slug("zr_city_walls") -> Slug("zr_walls")),
      links = Set(
        Article.Link(Slug("zr_walls"), Article.Link.Kind.Source, Article.Target("zralpha1990_walls")),
        Article.Link(Slug("zr_culture"), Article.Link.Kind.Source, Article.Target("zralpha1990_walls")),
        Article.Link(Slug("zr_messy"), Article.Link.Kind.Source, Article.Target("zralpha1990_walls")),
        Article.Link(Slug("zr_messy"), Article.Link.Kind.Article, Article.Target("zr_walls"))
      ),
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )

  private def served[A](role: Roles.Name)(work: ((Method, String, String) => String) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector(loopback),
        role,
        articles = ArticleService.InMemory(SharedState(state))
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
        work((method, path, body) =>
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .body(body)
            .send(client)
          OracleAnswer(Map.empty).of(response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def seeded(send: (Method, String, String) => String): Unit =
    val alpha = send(
      Method.PUT,
      "/api/sources/zralpha1990_walls",
      """{"title":"The Walls of Zrtown","authors":["Zrauthor, Ann","Zrwriter, Bo"],"year":1990,"status":"current",""" +
        """"edges":[{"dst":"zr_walls","kind":"references"}]}"""
    )
    assert(alpha.startsWith("200 "), alpha)
    val delta = send(Method.PUT, "/api/sources/zrdelta2010_survey", """{"title":"A Survey of Zrland"}""")
    assert(delta.startsWith("200 "), delta)

  private def backlink(slug: String, title: String): String =
    s"""  {\n    "id" : "$slug",\n    "kind" : "article",\n    "title" : "$title"\n  }"""

  private def resolved(id: String, source: String, article: String): String =
    s"""200 {\n  "article" : $article,\n  "id" : "$id",\n  "source" : $source\n}"""

  private def alpha(citekey: String): String =
    Vector(
      "{",
      "    \"authors\" : [",
      "      \"Zrauthor, Ann\",",
      "      \"Zrwriter, Bo\"",
      "    ],",
      s"    \"citekey\" : \"$citekey\",",
      "    \"doi\" : null,",
      "    \"status\" : \"current\",",
      "    \"title\" : \"The Walls of Zrtown\",",
      "    \"year\" : 1990",
      "  }"
    ).mkString("\n")

  test("a source's citing articles come by title through the library's existence check"):
    served(TestResearchDefaults.owner) { send =>
      seeded(send)
      assertNoDiff(
        send(Method.GET, "/api/sources/zralpha1990_walls/articles", ""),
        Vector(
          backlink(slug = "zr_messy", title = "Messy"),
          backlink(slug = "zr_culture", title = "The Zr culture"),
          backlink(slug = "zr_walls", title = "The walls of Zrtown")
        ).mkString("200 [\n", ",\n", "\n]")
      )
      assertNoDiff(send(Method.GET, "/api/sources/zrdelta2010_survey/articles", ""), "200 [\n]")
      val unknown = send(Method.GET, "/api/sources/zrnone2000_x/articles", "")
      assert(unknown.startsWith("404 ") && unknown.contains("\"NotFound\"") && unknown.contains("\"Missing\""), unknown)
      assert(send(Method.GET, "/api/sources/Not-A-Citekey/articles", "").startsWith("400 "))
    }

  test("resolve prefers a source, follows former citekeys and slugs, and otherwise names nothing"):
    served(TestResearchDefaults.owner) { send =>
      seeded(send)
      assertNoDiff(
        send(Method.GET, "/api/resolve/zralpha1990_walls", ""),
        resolved(id = "zralpha1990_walls", source = alpha("zralpha1990_walls"), article = "null")
      )
      val shadowed = send(Method.GET, "/api/resolve/zrdelta2010_survey", "")
      assert(shadowed.contains("\"article\" : null") && shadowed.contains("A Survey of Zrland"), shadowed)
      assertNoDiff(
        send(Method.GET, "/api/resolve/zr_city_walls", ""),
        resolved(
          id = "zr_city_walls",
          source = "null",
          article = "{\n    \"slug\" : \"zr_walls\",\n    \"title\" : \"The walls of Zrtown\"\n  }"
        )
      )
      val renamed =
        send(Method.POST, "/api/sources/zralpha1990_walls/rename", """{"newCitekey":"zralpha1991_walls"}""")
      assert(renamed.startsWith("200 "), renamed)
      assertNoDiff(
        send(Method.GET, "/api/resolve/zralpha1990_walls", ""),
        resolved(id = "zralpha1990_walls", source = alpha("zralpha1991_walls"), article = "null")
      )
      Vector("zr_nothing", "ZR_WALLS").foreach { asked =>
        assertNoDiff(
          send(Method.GET, s"/api/resolve/$asked", ""),
          resolved(id = asked, source = "null", article = "null")
        )
      }
    }

  test("the library's source view and neighbors name the articles research holds"):
    served(TestResearchDefaults.owner) { send =>
      seeded(send)
      val view = send(Method.GET, "/api/sources/zralpha1990_walls/view", "")
      assert(
        view.contains(
          "## Mentioned in articles (3)\n- [Messy](/article/zr_messy)\n- [The Zr culture](/article/zr_culture)\n" +
            "- [The walls of Zrtown](/article/zr_walls)"
        ),
        view
      )
      val neighbors = send(Method.GET, "/api/neighbors/zralpha1990_walls", "")
      assert(neighbors.contains("\"target\" : \"article\""), neighbors)
      assert(neighbors.contains("\"title\" : \"The walls of Zrtown\""), neighbors)
      val noted = send(
        Method.PUT,
        "/api/sources/zrnoted2020_links",
        """{"title":"Linked notes","notes":"See [[zr_walls]] and [[zr_absent]]."}"""
      )
      assert(noted.startsWith("200 "), noted)
      assert(noted.contains("[[zr_absent]] names no source and no article"), noted)
      assert(!noted.contains("[[zr_walls]] names no source"), noted)
    }

  test("the source articles and resolve operations require research.read"):
    served(TestResearchDefaults.reader) { send =>
      assert(send(Method.GET, "/api/sources/zralpha1990_walls/articles", "").startsWith("403 "))
      assert(send(Method.GET, "/api/resolve/zr_walls", "").startsWith("403 "))
      assert(send(Method.GET, "/api/articles/zr_walls/coverage", "").startsWith("403 "))
    }

  test("coverage refuses an article that records no filter, an unknown one and a malformed slug, each by outcome"):
    served(TestResearchDefaults.owner) { send =>
      val unrecorded = send(Method.GET, "/api/articles/zr_walls/coverage", "")
      assert(unrecorded.startsWith("404 ") && unrecorded.contains("\"Unrecorded\""), unrecorded)
      val former = send(Method.GET, "/api/articles/zr_city_walls/coverage", "")
      assert(former.startsWith("404 ") && former.contains("\"Unrecorded\""), former)
      val missing = send(Method.GET, "/api/articles/zr_nothing/coverage", "")
      assert(missing.startsWith("404 ") && missing.contains("\"Missing\""), missing)
      val malformed = send(Method.GET, "/api/articles/bad%20slug!/coverage", "")
      assert(malformed.startsWith("400 ") && malformed.contains("\"Malformed\""), malformed)
    }
