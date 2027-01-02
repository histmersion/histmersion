package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class PlaceCurationMcpSuite extends FunSuite:
  private def served[A](work: ((Method, String, String) => (Int, String)) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition =
      TestResearchComposition
        .Boot("histmersion { server { port = 8000 } }", Vector(loopback), TestResearchDefaults.owner)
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

  private def added(send: (Method, String, String) => (Int, String), id: String, label: String): Unit =
    assertEquals(
      send(
        Method.POST,
        "/api/places",
        s"""{"label":"$label","kind":"site","lon":36.4,"lat":39.9,"source":"a survey map","id":"$id"}"""
      )._1 / 100,
      2
    )

  test("a duplicate place merged over MCP resolves to the place it was merged into"):
    served { send =>
      added(send, id = "zz_fort", label = "Zzfort")
      added(send, id = "zz_fort_dup", label = "Zzfort again")
      val merged =
        send(
          Method.POST,
          "/mcp",
          call("place_merge")("""{"id":"zz_fort_dup","body":{"into":"zz_fort","reason":"same"}}""")
        )
      assert(merged._2.contains("zz_fort") && !merged._2.contains("\"isError\":true"), merged._2)
      assert(send(Method.GET, "/api/places/zz_fort_dup", "")._2.contains("Zzfort"))
    }

  test("a place nothing names is removed over MCP, and a second removal is flagged as an error"):
    served { send =>
      added(send, id = "zz_hut", label = "Zzhut")
      val removed = send(Method.POST, "/mcp", call("place_remove")("""{"id":"zz_hut","body":{"reason":"a typo"}}"""))
      assert(!removed._2.contains("\"isError\":true"), removed._2)
      assertEquals(send(Method.GET, "/api/places/zz_hut", "")._1, 404)
      val again = send(Method.POST, "/mcp", call("place_remove")("""{"id":"zz_hut","body":{}}"""))
      assert(again._2.contains("\"isError\":true"), again._2)
    }
