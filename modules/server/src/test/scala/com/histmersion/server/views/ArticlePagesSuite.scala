package com.histmersion
package server.views

import domain.research.articles.{ArticleService, ResearchState}
import server.{ServerPagesSuite, TestComposition, WebPage}
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.atomic.AtomicReference

final class ArticlePagesSuite extends FunSuite:
  private def served[A](
      role: Roles.Name,
      state: AtomicReference[ResearchState] = AtomicReference(ResearchState.empty)
  )(
      work: (AtomicReference[ResearchState], (Method, String, String) => ServerPagesSuite.Answered) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(
      "histmersion { server { port = 8000 } }",
      Vector(loopback),
      role,
      articles = ArticleService.InMemory(state)
    ).composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList ++ composition.pages.endpoints)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work(
          state,
          (method, path, body) =>
            val response = basicRequest
              .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
              .header("Content-Type", "application/json")
              .body(body)
              .followRedirects(false)
              .send(client)
            ServerPagesSuite.Answered(
              response.code.code,
              response.header("Location"),
              response.header(WebPage.policyHeader),
              response.body.merge
            )
        )
      finally client.close()
    }

  test("the index, aliases, full and fragment pages, missing and malformed slugs, redirect and CSP"):
    served(TestComposition.owner) { (state, send) =>
      val put = """{"title":"A & <title>","kind":"index","body":"# A heading\n\nSee [[zr_missing]]."}"""
      assertEquals(send(Method.PUT, "/api/articles/index", put).status, 200)
      assertEquals(send(Method.POST, "/api/articles/index/rename", """{"to":"zr_index"}""").status, 200)
      val before = state.get()
      val full = send(Method.GET, "/article/index", "")
      assertEquals((full.status, full.policy), (200, Some(WebPage.policy)))
      assert(full.body.contains("<title>A &amp; &lt;title&gt; · Histmersion</title>"), full.body)
      assert(full.body.contains("data-page=\"article\""), full.body)
      assert(full.body.contains("/web/style.css?v=0123456789abcdef0123456789abcdef"), full.body)
      val fragment = send(Method.GET, "/article/ZR_INDEX?fragment=true", "")
      assertEquals(fragment.status, 200)
      assert(fragment.body.startsWith("<h1>A heading</h1>"), fragment.body)
      assert(fragment.body.contains("format-notice has-warnings"), fragment.body)
      assert(
        fragment.body.contains("<span class=\"dangling\" title=\"unresolved link\">zr missing</span>"),
        fragment.body
      )
      assert(!fragment.body.contains("<!doctype"), fragment.body)
      Vector("zr_absent", "not%20a%20slug").foreach { slug =>
        val missing = send(Method.GET, s"/article/$slug?fragment=true", "")
        assertEquals(missing.status, 404)
        assert(missing.body.startsWith("<p>No article <code>"), missing.body)
      }
      val missing = send(Method.GET, "/article/zr_absent", "")
      assertEquals(missing.status, 404)
      assert(missing.body.contains("<title>Not found · Histmersion</title>"), missing.body)
      val redirect = send(Method.GET, "/articles", "")
      assertEquals((redirect.status, redirect.location), (302, Some("/article/index")))
      assertEquals(state.get(), before)
    }

  test("the anonymous role reads article and index pages and fragments without credentials, but cannot write"):
    val state = AtomicReference(ResearchState.empty)
    val article = """{"title":"Open article","kind":"concept","body":"## Open reading\n\nAvailable to readers."}"""
    served(TestComposition.owner, state) { (_, send) =>
      Vector("index", "zr_open").foreach { slug =>
        assertEquals(send(Method.PUT, s"/api/articles/$slug", article).status, 200)
      }
    }
    val before = state.get()
    served(Roles.anonymousRole, state) { (_, send) =>
      Vector("index", "zr_open").foreach { slug =>
        val full = send(Method.GET, s"/article/$slug", "")
        assertEquals((full.status, full.policy), (200, Some(WebPage.policy)))
        assert(full.body.contains("<title>Open article · Histmersion</title>"), full.body)
        assert(full.body.contains("<h2>Open reading</h2>"), full.body)
        val fragment = send(Method.GET, s"/article/$slug?fragment=true", "")
        assertEquals((fragment.status, fragment.policy), (200, Some(WebPage.policy)))
        assert(fragment.body.startsWith("<h1>Open article</h1>"), fragment.body)
        assert(fragment.body.contains("<h2>Open reading</h2>"), fragment.body)
        assert(!fragment.body.contains("<!doctype"), fragment.body)
      }
      val refused = send(Method.PUT, "/api/articles/zr_open", article)
      assertEquals(refused.status, 403, refused.body)
      assert(refused.body.contains("\"case\":\"NotPermitted\""), refused.body)
      assertEquals(state.get(), before)
    }

  test("a role without research.read reveals no article"):
    served(TestComposition.reader) { (_, send) =>
      val refused = send(Method.GET, "/article/index?fragment=true", "")
      assertEquals((refused.status, refused.policy), (403, Some(WebPage.policy)))
      assert(!refused.body.contains("No article"), refused.body)
    }

  test("hostile Markdown is sanitised and highlighting leaves URLs, attributes and entities intact"):
    served(TestComposition.owner) { (state, send) =>
      val put =
        """{"title":"walls","kind":"concept","body":"## walls\n\n<a href=\"javascript:alert(1)\">walls</a> <img src=\"x\" onerror=\"bad()\">\n\n[Walls](https://walls.test/walls?q=walls) &amp; walls. <script>walls()</script>"}"""
      assertEquals(send(Method.PUT, "/api/articles/zr_walls", put).status, 200)
      val before = state.get()
      val marked = send(Method.GET, "/article/zr_walls?fragment=true&q=walls", "")
      assertEquals(marked.status, 200)
      assert(marked.body.contains("data-matches="), marked.body)
      assert(marked.body.contains("href=\"https://walls.test/walls?q=walls\""), marked.body)
      assert(!marked.body.contains("href=\"javascript:"), marked.body)
      assert(!marked.body.contains("<script>"), marked.body)
      assert(!marked.body.contains("<img src=\"x\" onerror"), marked.body)
      assert(marked.body.contains("&amp;"), marked.body)
      assert(!marked.body.contains("&<mark"), marked.body)
      val attributes = """<[^>]*>""".r.findAllIn(marked.body).toVector
      assert(!attributes.exists(tag => !tag.startsWith("<mark ") && tag.contains("<mark")), marked.body)
      assertEquals(state.get(), before)
    }

  test(
    "source precedence, short and former citekeys, explicit labels, escaped links and old article slugs are rendered together"
  ):
    served(TestComposition.owner) { (state, send) =>
      val source = """{"title":"Source title","authors":["Reader, Ann"],"year":2000,"status":"contested","edges":[]}"""
      assertEquals(send(Method.PUT, "/api/sources/zrreader2000_walls", source).status, 200)
      assertEquals(
        send(Method.POST, "/api/sources/zrreader2000_walls/rename", """{"newCitekey":"zrreader2001_walls"}""").status,
        200
      )
      assertEquals(
        send(
          Method.PUT,
          "/api/articles/zrreader2001_walls",
          """{"title":"Article shadow","kind":"index","body":"Map."}"""
        ).status,
        200
      )
      assertEquals(
        send(Method.PUT, "/api/articles/zr_old", """{"title":"Other article","kind":"index","body":"Map."}""").status,
        200
      )
      assertEquals(send(Method.POST, "/api/articles/zr_old/rename", """{"to":"zr_new"}""").status, 200)
      val article =
        """{"title":"Readings","kind":"concept","body":"See [[zrreader2000_walls]], [[zrreader2001|the source]], [[zrreader2001_walls]] and \\[\\[zr_old\\]\\].\n\n## Not used\n\n[[zrreader2001_walls]]."}"""
      assertEquals(send(Method.PUT, "/api/articles/zr_readings", article).status, 200)
      val before = state.get()
      val page = send(Method.GET, "/article/zr_readings?fragment=true", "")
      assert(page.body.contains("href=\"/source/zrreader2001_walls\">Reader 2000</a>"), page.body)
      assert(page.body.contains("href=\"/source/zrreader2001_walls\">the source</a>"), page.body)
      assert(page.body.contains("data-slug=\"zr_new\" href=\"/article/zr_new\">Other article</a>"), page.body)
      assert(page.body.contains("Sources cited (1)"), page.body)
      assertEquals("class=\"cite-num\"".r.findAllIn(page.body).size, 3)
      assert(!page.body.drop(page.body.indexOf("<h2>Not used</h2>")).contains("class=\"cite-num\""), page.body)
      assert(page.body.contains("status-badge st-contested"), page.body)
      val sourcePage = send(Method.GET, "/source/zrreader2001_walls?fragment=true", "")
      assert(sourcePage.body.contains("data-slug=\"zr_readings\""), sourcePage.body)
      assertEquals(state.get(), before)
    }
