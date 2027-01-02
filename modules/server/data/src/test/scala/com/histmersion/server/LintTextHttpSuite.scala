package com.histmersion
package server

import domain.research.articles.{ArticleService, ResearchState}
import util.database.SharedState
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class LintTextHttpSuite extends FunSuite:
  private def served[A](work: ((Method, String, String) => (Int, String)) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val state = SharedState(ResearchState.empty)
    val composition = TestDataComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector(loopback),
        TestDataDefaults.owner,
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

  private def escaped: String = """The \\[\\[zz_nowhere\\]\\] say so.\n"""

  test("unsaved text is checked as the field it names, repaired with fix, and nothing is stored"):
    served { send =>
      val reported = send(Method.POST, "/api/lint/text", s"""{"text":"$escaped","field":"body"}""")
      assertEquals(reported._1, 200, reported._2)
      val report = readFromString[Json](reported._2).asObject.getOrElse(fail("no report"))
      assertEquals(report("subject").flatMap(_.asString), Some("text"))
      assert(report("issues").flatMap(_.asArray).exists(_.nonEmpty), reported._2)
      assertEquals(report("text").flatMap(_.asString), None)
      val fixed = send(Method.POST, "/api/lint/text", s"""{"text":"$escaped","fix":true}""")
      val repaired = readFromString[Json](fixed._2).asObject.getOrElse(fail("no report"))
      assertEquals(repaired("text").flatMap(_.asString), Some("The [[zz_nowhere]] say so.\n"))
      assert(repaired("fixed").flatMap(_.asArray).exists(_.nonEmpty), fixed._2)
      assertEquals(send(Method.GET, "/api/articles", "")._2.contains("zz_nowhere"), false)
    }

  test("the MCP tool answers the same report as Markdown, and an unknown field is refused"):
    served { send =>
      val tool = send(
        Method.POST,
        "/mcp",
        s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"lint_text","arguments":{"body":{"text":"$escaped","field":"summary"}}}}"""
      )
      assert(tool._2.contains("### text") && !tool._2.contains("\"isError\":true"), tool._2)
      assertEquals(send(Method.POST, "/api/lint/text", """{"text":"x","field":"title"}""")._1, 400)
    }
