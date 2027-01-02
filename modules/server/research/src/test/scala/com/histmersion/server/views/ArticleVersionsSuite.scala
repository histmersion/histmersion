package com.histmersion
package server.views

import domain.research.articles.{ArticleService, ResearchState}
import server.{OracleAnswer, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class ArticleVersionsSuite extends FunSuite:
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

  private def tidy: String =
    """{"title":"Tidy","kind":"concept","body":"## Overview\n\nTidy words here.\n","summary":"Tidy."}"""

  private def written(state: SharedState[ResearchState]): Unit =
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
      assert(send(Method.PATCH, "/api/articles/zr_tidy", """{"body":"Rewritten."}""").startsWith("200 "))
      assert(send(Method.PATCH, "/api/articles/zr_tidy", """{"summary":"Short."}""").startsWith("200 "))
    }

  test("an article creation saves no version; each later write saves the text it replaced, newest first"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
      assertNoDiff(send(Method.GET, "/api/articles/zr_tidy/versions", ""), "200 [\n]")
    }
    written(state)
    served(TestResearchDefaults.researcher, state) { send =>
      val listed = send(Method.GET, "/api/articles/zr_tidy/versions", "")
      assert(listed.startsWith("200 "), listed)
      assertEquals("\"id\"".r.findAllMatchIn(listed).size, 3, listed)
      assert(listed.indexOf("\"id\" : 3") < listed.indexOf("\"id\" : 1"), listed)
      assert(listed.contains("\"wordCount\" : 1"), listed)
      val first = send(Method.GET, "/api/articles/zr_tidy/versions/1", "")
      assert(first.startsWith("200 ") && first.contains("Tidy words here."), first)
    }

  test("an unknown version and an unknown article are both not found, each with its own problem"):
    val state = SharedState(ResearchState.empty)
    written(state)
    served(TestResearchDefaults.researcher, state) { send =>
      val version = send(Method.GET, "/api/articles/zr_tidy/versions/999999", "")
      assert(version.startsWith("404 ") && version.contains("Unversioned"), version)
      val article = send(Method.GET, "/api/articles/zr_nothing/versions", "")
      assert(article.startsWith("404 ") && article.contains("Missing"), article)
      val elsewhere = send(Method.GET, "/api/articles/zr_nothing/versions/1", "")
      assert(elsewhere.startsWith("404 ") && elsewhere.contains("Missing"), elsewhere)
    }

  test("article_versions and article_version over MCP answer master's Markdown"):
    val state = SharedState(ResearchState.empty)
    written(state)
    served(TestResearchDefaults.researcher, state) { send =>
      val listed = send(
        Method.POST,
        "/mcp",
        """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"article_versions",""" +
          """"arguments":{"slug":"ZR_TIDY"}}}"""
      )
      assert(listed.contains("### 2 version(s) of ZR_TIDY") && listed.contains(" · 1 word — Tidy."), listed)
      val one = send(
        Method.POST,
        "/mcp",
        """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"article_version",""" +
          """"arguments":{"slug":"zr_tidy","versionId":2}}}"""
      )
      assert(one.contains("### Version 2 of zr_tidy") && one.contains("Rewritten."), one)
    }

  test("history reads need research.read: a reader is refused"):
    val state = SharedState(ResearchState.empty)
    written(state)
    served(TestResearchDefaults.reader, state) { send =>
      assert(send(Method.GET, "/api/articles/zr_tidy/versions", "").startsWith("403 "))
      assert(send(Method.GET, "/api/articles/zr_tidy/versions/1", "").startsWith("403 "))
    }
