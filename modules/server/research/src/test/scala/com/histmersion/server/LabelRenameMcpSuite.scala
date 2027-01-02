package com.histmersion
package server

import domain.research.articles.{ArticleService, ResearchState, Slug}
import util.database.SharedState
import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class LabelRenameMcpSuite extends FunSuite:
  private def served[A](state: SharedState[ResearchState])(work: ((Method, String, String) => (Int, String)) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector(loopback),
        TestResearchDefaults.owner,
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
          (response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def call(tool: String)(arguments: String): String =
    s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}"""

  private def tools: String = """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}"""

  test("every kind master's rename_label renamed is renamed over MCP, and what names the old label reads the new"):
    val state = SharedState(ResearchState.empty)
    served(state) { send =>
      val listed = send(Method.POST, "/mcp", tools)._2
      Vector("rename_article", "event_rename", "place_rename", "goal_rename").foreach(name =>
        assert(listed.contains(s"\"$name\""), name)
      )
      assertEquals(
        send(
          Method.PUT,
          "/api/articles/zr_walls",
          """{"title":"Walls","kind":"concept","body":"## Overview\n\nThe walls.\n","summary":"Walls."}"""
        )._1,
        200
      )
      val article =
        send(Method.POST, "/mcp", call("rename_article")("""{"slug":"zr_walls","body":{"to":"zr_city_walls"}}"""))
      assert(article._2.contains("zr_city_walls") && !article._2.contains("\"isError\":true"), article._2)
      assert(state.get().articles.contains(Slug("zr_city_walls")))
      assertEquals(send(Method.GET, "/api/articles/zr_walls", "")._1, 200)

      assertEquals(
        send(
          Method.POST,
          "/api/places",
          """{"label":"Zzcamp","kind":"site","lon":36.4,"lat":39.9,"source":"a survey map","id":"zz_camp"}"""
        )._1 / 100,
        2
      )
      val place = send(Method.POST, "/mcp", call("place_rename")("""{"id":"zz_camp","body":{"to":"zz_camp_north"}}"""))
      assert(place._2.contains("zz_camp_north") && !place._2.contains("\"isError\":true"), place._2)
      assert(send(Method.GET, "/api/places/zz_camp_north", "")._2.contains("Zzcamp"))

      assertEquals(
        send(
          Method.PUT,
          "/api/events/zz_ash",
          """{"label":"Ash over Zzport","kind":"eruption","timeSpan":{"notBefore":-1620,"notAfter":-1600}}"""
        )._1 / 100,
        2
      )
      val event = send(Method.POST, "/mcp", call("event_rename")("""{"id":"zz_ash","body":{"to":"zz_ashfall"}}"""))
      assert(event._2.contains("zz_ashfall") && !event._2.contains("\"isError\":true"), event._2)
      assert(send(Method.GET, "/api/events/zz_ash", "")._2.contains("zz_ashfall"))

      assertEquals(send(Method.PUT, "/api/goals/zz_goal", """{"title":"A goal"}""")._1 / 100, 2)
      val goal = send(Method.POST, "/mcp", call("goal_rename")("""{"slug":"zz_goal","body":{"to":"zz_goal_two"}}"""))
      assert(goal._2.contains("zz_goal_two") && !goal._2.contains("\"isError\":true"), goal._2)
      assert(send(Method.GET, "/api/goals/zz_goal", "")._2.contains("zz_goal_two"))
    }

  test("ingest over MCP queues an inline document, and refuses a path without a corpus folder or both kinds at once"):
    served(SharedState(ResearchState.empty)) { send =>
      assert(send(Method.POST, "/mcp", tools)._2.contains("\"ingest\""))
      val inline = send(
        Method.POST,
        "/mcp",
        call("ingest")(
          """{"body":{"citekey":"zz_inline2026","base64":"JVBERi0xLjQgZml4dHVyZQ==","filename":"inline.pdf"}}"""
        )
      )
      assert(inline._2.contains("zz_inline2026") && inline._2.contains("Follow it with `job` until"), inline._2)
      assert(!inline._2.contains("\"isError\":true"), inline._2)
      val noCorpus = send(
        Method.POST,
        "/mcp",
        call("ingest")("""{"body":{"citekey":"zz_path2026","path":"papers/zz.pdf"}}""")
      )
      assert(noCorpus._2.contains("\"isError\":true") && noCorpus._2.contains("corpus"), noCorpus._2)
      val both = send(
        Method.POST,
        "/mcp",
        call("ingest")("""{"body":{"citekey":"zz_both2026","path":"a.pdf","base64":"JVBERg=="}}""")
      )
      assert(both._2.contains("\"isError\":true") && both._2.contains("not both"), both._2)
      val garbled = send(
        Method.POST,
        "/mcp",
        call("ingest")("""{"body":{"citekey":"zz_bad2026","base64":"%%%"}}""")
      )
      assert(garbled._2.contains("\"isError\":true") && garbled._2.contains("base64"), garbled._2)
      assertEquals(
        send(Method.POST, "/api/ingest/local", """{"citekey":"zz_rest2026","base64":"JVBERi0xLjQgcmVzdA=="}""")._1,
        202
      )
    }

  test("a rename over MCP refused by its rules is flagged as an error"):
    served(SharedState(ResearchState.empty)) { send =>
      val missing = send(Method.POST, "/mcp", call("goal_rename")("""{"slug":"zz_none","body":{"to":"zz_other"}}"""))
      assert(missing._2.contains("\"isError\":true"), missing._2)
    }
