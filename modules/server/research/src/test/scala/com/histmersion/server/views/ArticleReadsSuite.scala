package com.histmersion
package server.views

import domain.automation.subjects.{Goal, Subject, SubjectService, SubjectState}
import domain.research.articles.{ArticleService, ResearchState}
import server.{OracleAnswer, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.runtime.Scope
import util.settings.{Access, Roles}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class ArticleReadsSuite extends FunSuite:
  private def served[A](
      role: Roles.Name,
      state: SharedState[ResearchState],
      subjects: SubjectState = SubjectState.empty
  )(
      work: ((Method, String, String) => String) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector(loopback),
        role,
        articles = ArticleService.InMemory(state),
        subjects = SubjectService.InMemory(SharedState(subjects))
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
            .header("Accept", "application/json, text/event-stream")
            .body(body)
            .send(client)
          OracleAnswer(Map.empty).of(response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def written: SharedState[ResearchState] =
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      val walls =
        """{"title":"The walls","kind":"concept","body":"## Walls\n\nThe walls rose. See [[zr_index]].\n",""" +
          """"summary":"When the walls rose.","tags":["zr-art"]}"""
      val harbour = """{"title":"The harbour myth","kind":"myth","body":"A hero founded it. See [[zr_walls]].\n"}"""
      val index = """{"title":"Zr index","kind":"index","body":"- [[zr_walls]]\n- [[zr_missing]]\n"}"""
      assert(send(Method.PUT, "/api/articles/zr_walls", walls).startsWith("200 "))
      assert(send(Method.PUT, "/api/articles/zr_harbour", harbour).startsWith("200 "))
      assert(send(Method.PUT, "/api/articles/zr_index", index).startsWith("200 "))
    }
    state

  private def call(tool: String, arguments: String): String =
    s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}"""

  test("the list counts every article, by kind then title, and narrows by kind, title and text"):
    val state = written
    served(TestResearchDefaults.researcher, state) { send =>
      val all = send(Method.GET, "/api/articles", "")
      assert(all.startsWith("200 "), all)
      assert(all.contains("\"total\" : 3"), all)
      assert(all.indexOf("zr_walls") < all.indexOf("zr_index"), all)
      assert(all.indexOf("zr_index") < all.indexOf("zr_harbour"), all)
      assert(all.contains("\"state\" : \"unreviewed\""), all)
      val myths = send(Method.GET, "/api/articles?kind=MYTH", "")
      assert(myths.contains("\"total\" : 1") && myths.contains("zr_harbour"), myths)
      val titled = send(Method.GET, "/api/articles?title=HARB", "")
      assert(titled.contains("\"total\" : 1") && titled.contains("zr_harbour"), titled)
      val unfinished = send(Method.GET, "/api/articles?text=harb", "")
      assert(unfinished.contains("\"total\" : 1") && unfinished.contains("zr_harbour"), unfinished)
      val paged = send(Method.GET, "/api/articles?limit=1&offset=1", "")
      assert(paged.contains("\"next\" : 2") && paged.contains("\"offset\" : 1"), paged)
      assert(paged.contains("zr_index") && !paged.contains("zr_harbour"), paged)
    }

  test("REST and MCP share the declared goal parameter and filter through automation's source links"):
    val state = written
    val subjects = SubjectState.empty
      .modify(_.links)
      .setTo(
        Vector(
          Goal.Link(Goal.Slug("zr-focus"), Goal.Link.Kind.Source, Subject("zralpha1990_walls")),
          Goal.Link(Goal.Slug("zr-focus"), Goal.Link.Kind.Article, Subject("zr_harbour"))
        )
      )
    served(TestResearchDefaults.owner, state, subjects) { send =>
      val source = """{"title":"The walls source","edges":[]}"""
      assert(send(Method.PUT, "/api/sources/zralpha1990_walls", source).startsWith("200 "))
      val cited = """{"body":"The walls rose [[zralpha1990_walls]]."}"""
      assert(send(Method.PATCH, "/api/articles/zr_walls", cited).startsWith("200 "))
      val listed = send(Method.GET, "/api/articles?goal=zr-focus", "")
      assert(listed.startsWith("200 ") && listed.contains("\"total\" : 1"), listed)
      assert(listed.contains("zr_walls") && !listed.contains("zr_harbour") && !listed.contains("zr_index"), listed)
      val unknown = send(Method.GET, "/api/articles?goal=zr-absent", "")
      assert(unknown.startsWith("200 ") && unknown.contains("\"total\" : 0"), unknown)
      val tool = send(Method.POST, "/mcp", call(tool = "list_articles", arguments = """{"goal":"zr-focus"}"""))
      assert(tool.startsWith("200 ") && tool.contains("**zr_walls**") && !tool.contains("zr_harbour"), tool)
      val none = send(Method.POST, "/mcp", call(tool = "list_articles", arguments = """{"goal":"zr-absent"}"""))
      assert(none.startsWith("200 ") && none.contains("No matching articles"), none)
    }

  test("one article reads by any case, brief leaves out the formatting and coverage, and an unknown is not found"):
    val state = written
    served(TestResearchDefaults.owner, state) { send =>
      val full = send(Method.GET, "/api/articles/ZR_INDEX", "")
      assert(full.startsWith("200 ") && full.contains("wikilink-unresolved"), full)
      val brief = send(Method.GET, "/api/articles/zr_index?brief=true", "")
      assert(brief.contains("\"formatting\" : [\n  ]") && brief.contains("\"coverage\" : null"), brief)
      val noting = """{"title":"Notes on walls","notes":"See [[zr_walls|the walls]].","edges":[]}"""
      val put = send(Method.PUT, "/api/sources/zrnotes2001_walls", noting)
      assert(put.startsWith("200 "), put)
      val walls = send(Method.GET, "/api/articles/zr_walls", "")
      assert(walls.contains("\"id\" : \"zr_harbour\"") && walls.contains("\"id\" : \"zr_index\""), walls)
      assert(walls.indexOf("\"id\" : \"zr_index\"") < walls.indexOf("\"id\" : \"zrnotes2001_walls\""), walls)
      assert(walls.contains("\"kind\" : \"source\""), walls)
      val missing = send(Method.GET, "/api/articles/zr_nothing", "")
      assert(missing.startsWith("404 ") && missing.contains("Missing"), missing)
    }

  test("get_article and list_articles answer Markdown, parts selected and in the article's order"):
    val state = written
    served(TestResearchDefaults.researcher, state) { send =>
      val whole = send(Method.POST, "/mcp", call(tool = "get_article", arguments = """{"slug":"zr_walls"}"""))
      assert(whole.contains("# The walls") && whole.contains("## Backlinks (2)"), whole)
      val summary =
        send(Method.POST, "/mcp", call(tool = "get_article", arguments = """{"slug":"zr_walls","parts":"summary"}"""))
      assert(summary.contains("_When the walls rose._") && !summary.contains("## Walls"), summary)
      val none =
        send(Method.POST, "/mcp", call(tool = "get_article", arguments = """{"slug":"zr_walls","parts":"all"}"""))
      assert(none.contains("_(no parts selected)_"), none)
      val unknown = send(Method.POST, "/mcp", call(tool = "get_article", arguments = """{"slug":"zr_nothing"}"""))
      assert(unknown.contains("\"isError\" : true") && unknown.contains("no article has this slug"), unknown)
      val listed = send(Method.POST, "/mcp", call(tool = "list_articles", arguments = """{"text":"walls","limit":1}"""))
      assert(listed.contains("### 1 of 3 article(s)") && listed.contains("**zr_walls**"), listed)
    }

  test("reads need research.read: a reader is refused"):
    val state = written
    served(TestResearchDefaults.reader, state) { send =>
      assert(send(Method.GET, "/api/articles", "").startsWith("403 "))
      assert(send(Method.GET, "/api/articles/zr_walls", "").startsWith("403 "))
    }
