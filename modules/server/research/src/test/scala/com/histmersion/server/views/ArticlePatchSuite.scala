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

final class ArticlePatchSuite extends FunSuite:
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

  private def tidy: String = """{"title":"Tidy","kind":"concept","body":"## Overview\n\nTidy.\n","tags":["zr-art"]}"""

  private def written(state: SharedState[ResearchState]): Option[Article] =
    state.get().articles.get(Slug("zr_tidy"))

  test("a patch changes only the named parts and keeps the replaced body as a version"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
      val patched = send(
        Method.PATCH,
        "/api/articles/ZR_TIDY",
        """{"title":"Tidier","append":"More.","section":"overview","tags":{"add":["walls"]}}"""
      )
      assert(patched.startsWith("200 ") && patched.contains("\"Tidier\""), patched)
    }
    assertEquals(
      written(state).map(article => (article.title, article.body, article.tags)),
      Some(
        (
          Article.Title("Tidier"),
          Article.Body("## Overview\n\nTidy.\n\nMore."),
          Vector(Article.Tag("zr-art"), Article.Tag("walls"))
        )
      )
    )
    assertEquals(state.get().versions.map(_.version.body), Vector(Article.Body("## Overview\n\nTidy.\n")))

  test("patch_article over MCP takes the patch as its body and answers the article's Markdown"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
      val answered = send(
        Method.POST,
        "/mcp",
        """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"patch_article",""" +
          """"arguments":{"slug":"zr_tidy","body":{"append":"## Unresolved\n\nWho."}}}}"""
      )
      assert(answered.contains("## Unresolved") && !answered.contains("\"isError\" : true"), answered)
    }
    assertEquals(written(state).map(_.body), Some(Article.Body("## Overview\n\nTidy.\n\n## Unresolved\n\nWho.")))

  test("each refused patch answers its status and writes nothing"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
      val before = state.get()
      Vector(
        ("/api/articles/zr_tidy", """{"append":"x","section":"No such"}""", "404"),
        ("/api/articles/zr_tidy?strict=true", """{"append":"<div> never closed"}""", "400"),
        ("/api/articles/zr_tidy", """{"nope":1}""", "400"),
        ("/api/articles/zr_tidy", """{"kind":"Not A Kind!"}""", "400"),
        ("/api/articles/zr_tidy", """{"title":"x","ifUpdatedAt":"2000-01-01T00:00:00Z"}""", "409"),
        ("/api/articles/zr_nothing", """{"title":"x"}""", "404"),
        (
          "/api/articles/zr_tidy",
          """{"critiqueReasons":[{"src":"zrnone2000_x","dst":"zrnone2001_y","reason":"x"}]}""",
          "400"
        )
      ).foreach { (path, body, status) =>
        val answer = send(Method.PATCH, path, body)
        assertEquals(answer.take(3), status, s"$path $body: $answer")
        assertEquals(state.get(), before, s"$path $body")
      }
    }

  test("a patch needs research.write: a reader and a reader of the research are refused and nothing is written"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
    }
    val before = state.get()
    Vector(TestResearchDefaults.reader, TestResearchDefaults.researcher).foreach { role =>
      served(role, state) { send =>
        assert(send(Method.PATCH, "/api/articles/zr_tidy", """{"title":"x"}""").startsWith("403 "), role.toString)
      }
    }
    assertEquals(state.get(), before)
