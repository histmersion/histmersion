package com.histmersion
package server

import api.data.exchange.Merge
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class MergeHttpSuite extends FunSuite:
  private def fixture(role: Roles.Name)(work: ((String, String, String) -> (Int, String)) -> Unit): Unit =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback"))
    val composition = TestDataComposition.Boot(TestDataDefaults.bundled, Vector(loopback), role).composition
    val served = composition.served.toList
    val options = composition.options
    Scope.supervised {
      val binding =
        summon[Scope].lending(NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      try
        work((method, path, body) =>
          val result = basicRequest
            .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .contentType(if path == "/api/merge/resolutions" then "text/plain" else "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(body)
            .send(backend)
          result.code.code -> result.body.merge
        )
      finally backend.close()
    }

  private def digest: String = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
  private def document: String =
    """{"resolutions":{"resolve":[{"issue":"S-one","decision":"keep-right"}],"policy":{}}}"""

  test("HTTP session writes preserve selections and refuse lost revision checks"):
    fixture(TestDataDefaults.owner) { send =>
      val path = s"/api/merge/sessions/$digest"
      val empty = send("GET", path, "")
      assertEquals(empty._1, 200)
      assertEquals(readFromString[Merge.Session](empty._2).updatedAt, None)
      val saved = send("PUT", path, document)
      assertEquals(saved._1, 200, saved._2)
      val current = readFromString[Merge.Session](saved._2)
      assert(current.updatedAt.nonEmpty)
      assertEquals(send("GET", path, "")._2, saved._2)
      val stale = send("PUT", path, document)
      assertEquals(stale._1, 409, stale._2)
      assert(stale._2.contains("Concurrent"))
      val updated = send("PUT", path, writeToString(Merge.Session.Change(current.updatedAt, current.resolutions)))
      assertEquals(updated._1, 200, updated._2)
      assert(readFromString[Merge.Session](updated._2).updatedAt != current.updatedAt)
    }

  test("HTTP parses YAML once and history fixed routes precede the id capture"):
    fixture(TestDataDefaults.owner) { send =>
      val parsed = send("POST", "/api/merge/resolutions", "resolve:\n  S-one: keep-right\n")
      assertEquals(parsed._1, 200, parsed._2)
      assertEquals(
        readFromString[Merge.Resolution](parsed._2).resolve.map(_.decision),
        Vector(Merge.Text("keep-right"))
      )
      assertEquals(send("POST", "/api/merge/resolutions", "unexpected: true\n")._1, 400)
      assertEquals(send("GET", "/api/merges", "")._1, 200)
      assertEquals(send("GET", "/api/merges/ledger?limit=1", "")._1, 200)
      val invalid = send("GET", "/api/merges/ledger?limit=0", "")
      assertEquals(invalid._1, 400, invalid._2)
      assert(invalid._2.contains("InvalidLimit"), invalid._2)
      assertEquals(send("GET", "/api/merges/not-an-id", "")._1, 400)
      assertEquals(send("GET", "/api/merges/abcdef", "")._1, 404)
      assertEquals(send("POST", "/api/merge/plan", """{"bundle":"bad"}""")._1, 400)
    }

  test("MCP retains the read-only merges action tool and flags invalid requests"):
    fixture(TestDataDefaults.owner) { send =>
      val listed = send(
        "POST",
        "/mcp",
        """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"merges","arguments":{}}}"""
      )
      assertEquals(listed._1, 200, listed._2)
      assert(listed._2.contains("Merges"), listed._2)
      val missing = send(
        "POST",
        "/mcp",
        """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"merges","arguments":{"action":"show"}}}"""
      )
      assert(missing._2.contains("\"isError\":true"), missing._2)
      val parsed = send(
        "POST",
        "/mcp",
        """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"merge_resolutions","arguments":{"body":"resolve: {}\n"}}}"""
      )
      assert(!parsed._2.contains("\"isError\":true"), parsed._2)
      assert(parsed._2.contains("Merge resolutions"), parsed._2)
    }

  test("a read-only principal cannot save a session"):
    fixture(TestDataDefaults.reader) { send =>
      assertEquals(send("PUT", s"/api/merge/sessions/$digest", document)._1, 403)
      assertEquals(send("POST", "/api/merge/import", s"""{"bundle":"$digest","dryRun":true}""")._1, 403)
      assertEquals(send("POST", "/api/bundle/import", "")._1, 403)
    }
