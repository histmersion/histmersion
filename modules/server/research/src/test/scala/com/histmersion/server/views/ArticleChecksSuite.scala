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

final class ArticleChecksSuite extends FunSuite:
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

  private def stored: SharedState[ResearchState] =
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/articles/zr_tidy", tidy).startsWith("200 "))
    }
    state

  test("edits are checked against the stored body and nothing is written, even when one fails"):
    val state = stored
    val before = state.get()
    served(TestResearchDefaults.researcher, state) { send =>
      val checked = send(
        Method.POST,
        "/api/articles/zr_tidy/check",
        """{"edits":[{"op":"replace","anchor":"Tidy words","text":"Neat words"},""" +
          """{"op":"delete","anchor":"no such passage"}]}"""
      )
      assert(checked.startsWith("200 "), checked)
      assert(checked.contains("\"body\" : \"## Overview\\n\\nNeat words here.\\n\""), checked)
      assert(checked.contains("\"problem\" : null"), checked)
      assert(
        checked.contains(
          "edit 2 (delete \\\"no such passage\\\"): anchor: it is not in the article — copy it exactly from the " +
            "current body (earlier edits included)"
        ),
        checked
      )
      assert(checked.contains("\"wordsBefore\" : 5") && checked.contains("\"wordsAfter\" : 5"), checked)
    }
    assertEquals(state.get(), before)

  test("exactly one of edits and body; edits need a stored article, a whole draft does not"):
    val state = stored
    served(TestResearchDefaults.researcher, state) { send =>
      val neither = send(Method.POST, "/api/articles/zr_tidy/check", "{}")
      assert(neither.startsWith("400 ") && neither.contains("Undrafted"), neither)
      assert(neither.contains("give exactly one of edits, body"), neither)
      val both = send(
        Method.POST,
        "/api/articles/zr_tidy/check",
        """{"edits":[{"op":"delete","anchor":"x"}],"body":"y"}"""
      )
      assert(both.startsWith("400 ") && both.contains("Overdrafted"), both)
      val missing = send(Method.POST, "/api/articles/zr_new/check", """{"edits":[{"op":"delete","anchor":"x"}]}""")
      assert(missing.startsWith("404 ") && missing.contains("Missing"), missing)
      val fresh = send(Method.POST, "/api/articles/zr_new/check", """{"body":"## Overview\n\nNew words."}""")
      assert(fresh.startsWith("200 ") && fresh.contains("\"wordsBefore\" : 0"), fresh)
      assert(fresh.contains("still a paragraph with no [[citekey]]: \\\"New words.\\\""), fresh)
      val unknown = send(Method.POST, "/api/articles/zr_tidy/check", """{"body":"x","nope":1}""")
      assert(unknown.startsWith("400 ") && unknown.contains("nope"), unknown)
    }

  test("check_edits over MCP answers master's Markdown"):
    val state = stored
    served(TestResearchDefaults.researcher, state) { send =>
      val checked = send(
        Method.POST,
        "/mcp",
        """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"check_edits",""" +
          """"arguments":{"slug":"zr_tidy","body":{"edits":[{"op":"delete","anchor":"## Overview"}]}}}}"""
      )
      assert(checked.contains("## Check of [[zr_tidy]] (concept)\\n\\n5 → 3 words."), checked)
      assert(checked.contains("- edit 1 (delete \\\"## Overview\\\"): applies"), checked)
    }

  test("a check needs research.read: a reader is refused"):
    val state = stored
    served(TestResearchDefaults.reader, state) { send =>
      assert(send(Method.POST, "/api/articles/zr_tidy/check", """{"body":"x"}""").startsWith("403 "))
    }
