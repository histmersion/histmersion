package com.histmersion
package server.views

import domain.research.articles.{Article, ArticleService, ResearchState, Slug}
import server.{OracleAnswer, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class ArticleRenamesSuite extends FunSuite:
  private def served[A](role: Roles.Name, state: SharedState[ResearchState])(
      work: ((Method, String, String) => String) -> A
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

  private def walls: String =
    """{"title":"Walls","kind":"concept","body":"## Overview\n\nThe walls.\n","summary":"Walls."}"""

  private def index: String =
    """{"title":"Index","kind":"index","body":"- [[zr_walls]]\n- [[zr_harbour|the harbour]]\n","summary":"An index."}"""

  private def harbour: String =
    """{"title":"Harbour","kind":"concept","body":"## Overview\n\nSee [[zr_walls]].\n","summary":"Harbour."}"""

  private def written(state: SharedState[ResearchState]): Unit =
    served(TestResearchDefaults.owner, state) { send =>
      Vector("zr_walls" -> walls, "zr_index" -> index, "zr_harbour" -> harbour).foreach { (slug, body) =>
        assert(send(Method.PUT, s"/api/articles/$slug", body).startsWith("200 "), slug)
      }
    }

  test("a rename answers master's record; the old slug reads, patches and lists versions of the renamed article"):
    val state = SharedState(ResearchState.empty)
    written(state)
    served(TestResearchDefaults.owner, state) { send =>
      assertNoDiff(
        send(Method.POST, "/api/articles/ZR_WALLS/rename", """{"to":" zr_city_walls "}"""),
        """200 {
          |  "entity" : "article",
          |  "from" : "zr_walls",
          |  "rewritten" : [
          |    "zr_harbour",
          |    "zr_index"
          |  ],
          |  "to" : "zr_city_walls"
          |}""".stripMargin
      )
      assert(state.get().articles.contains(Slug("zr_city_walls")))
      assertEquals(
        state.get().articles.get(Slug("zr_index")).map(_.body),
        Some(Article.Body("- [[zr_city_walls]]\n- [[zr_harbour|the harbour]]\n"))
      )
      val versions = send(Method.GET, "/api/articles/zr_walls/versions", "")
      assert(versions.startsWith("200 [\n]"), versions)
      val patched = send(Method.PATCH, "/api/articles/zr_walls", """{"title":"City walls"}""")
      assert(patched.startsWith("200 ") && patched.contains("\"slug\" : \"zr_city_walls\""), patched)
      val listed = send(Method.GET, "/api/articles/zr_walls/versions", "")
      assert(listed.contains("\"slug\" : \"zr_city_walls\""), listed)
    }

  test("each refused rename answers its status and problem and changes nothing"):
    val state = SharedState(ResearchState.empty)
    written(state)
    val before = state.get()
    served(TestResearchDefaults.owner, state) { send =>
      Vector(
        ("/api/articles/zr_walls/rename", """{"to":"zr_index"}""", "409 ", "Taken"),
        ("/api/articles/zr_walls/rename", """{"to":"zr_walls"}""", "409 ", "Taken"),
        ("/api/articles/zr_walls/rename", """{"to":"Bad Slug"}""", "400 ", "Malformed"),
        ("/api/articles/zr_walls/rename", """{"to":"ZR_CITY"}""", "400 ", "Malformed"),
        ("/api/articles/zr_nothing/rename", """{"to":"zr_other"}""", "404 ", "Missing"),
        ("/api/articles/zr_walls/rename", """{"to":"zr_other","by":"x"}""", "400 ", "")
      ).foreach { (path, body, status, problem) =>
        val answer = send(Method.POST, path, body)
        assert(answer.startsWith(status) && answer.contains(problem), answer)
      }
      assert(send(Method.POST, "/api/articles/zr_harbour/rename", """{"to":"zr_port"}""").startsWith("200 "))
      val aliased = send(Method.POST, "/api/articles/zr_walls/rename", """{"to":"zr_harbour"}""")
      assert(aliased.startsWith("409 ") && aliased.contains("Aliased"), aliased)
    }
    assertEquals(state.get().articles.get(Slug("zr_walls")), before.articles.get(Slug("zr_walls")))

  test("a delete by an old slug removes the renamed article; again it is not found"):
    val state = SharedState(ResearchState.empty)
    written(state)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.POST, "/api/articles/zr_walls/rename", """{"to":"zr_city_walls"}""").startsWith("200 "))
      assertNoDiff(
        send(Method.DELETE, "/api/articles/zr_walls", ""),
        """200 {
          |  "deleted" : true,
          |  "slug" : "zr_city_walls"
          |}""".stripMargin
      )
      val again = send(Method.DELETE, "/api/articles/zr_city_walls", "")
      assert(again.startsWith("404 ") && again.contains("Missing"), again)
      val versions = send(Method.GET, "/api/articles/zr_walls/versions", "")
      assert(versions.startsWith("404 "), versions)
    }
    assertEquals(state.get().articles.keySet, Set(Slug("zr_index"), Slug("zr_harbour")))
    assertEquals(state.get().aliases, Map.empty[Slug, Slug])

  test("rename is on MCP too, delete is REST and CLI only, and both need research.write"):
    val state = SharedState(ResearchState.empty)
    written(state)
    served(TestResearchDefaults.owner, state) { send =>
      val tools = send(Method.POST, "/mcp", """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}""")
      assert(tools.contains("\"patch_article\""), tools)
      assert(tools.contains("\"rename_article\""), tools)
      assert(!tools.contains("delete_article"), tools)
    }
    Vector(TestResearchDefaults.reader, TestResearchDefaults.researcher).foreach { role =>
      served(role, state) { send =>
        assert(
          send(Method.POST, "/api/articles/zr_walls/rename", """{"to":"zr_x"}""").startsWith("403 "),
          role.toString
        )
        assert(send(Method.DELETE, "/api/articles/zr_walls", "").startsWith("403 "), role.toString)
      }
    }
    assertEquals(state.get().articles.keySet, Set(Slug("zr_walls"), Slug("zr_index"), Slug("zr_harbour")))
