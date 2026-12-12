package com.histmersion
package server.views

import domain.research.articles.{ArticleService, ResearchState}
import server.TestComposition
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.atomic.AtomicReference

final class ArticleExportSuite extends FunSuite:
  private def served[A](role: Roles.Name, state: AtomicReference[ResearchState])(
      work: ((Method, String, String) => (Int, String)) -> A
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
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path, body) =>
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/plain, text/event-stream")
            .body(body)
            .send(client)
          (response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def tidy: String =
    """{"title":"Tidy","kind":"concept","body":"## Overview\n\nTidy words here.\n","summary":"Tidy."}"""

  private def tool(slug: String): String =
    s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"export_article","arguments":{"slug":"$slug"}}}"""

  private def toolText(body: String): String =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    readFromString(payload)(using JsonCodec.jsonValueCodec).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(fail(s"no MCP text in $body"))

  test("REST, MCP and old slugs export the same current note without changing the article or history"):
    val state = AtomicReference(ResearchState.empty)
    served(TestComposition.owner, state) { send =>
      assertEquals(send(Method.PUT, "/api/articles/zr_tidy", tidy)._1, 200)
      assertEquals(send(Method.POST, "/api/articles/zr_tidy/rename", """{"to":"zr_neat"}""")._1, 200)
      assertEquals(send(Method.POST, "/api/articles/zr_neat/rename", """{"to":"zr_final"}""")._1, 200)
    }
    val before = state.get()
    served(TestComposition.researcher, state) { send =>
      val (status, note) = send(Method.GET, "/api/articles/ZR_FINAL/export", "")
      assertEquals(status, 200)
      assertNoDiff(
        note,
        "---\ntype: concept\nslug: zr_final\ntitle: Tidy\nsummary: Tidy.\nregions: []\ntags: []\n" +
          "period_start: null\nperiod_end: null\n---\n\n## Overview\n\nTidy words here.\n"
      )
      Vector("zr_tidy", "zr_neat", "zr_final").foreach { slug =>
        assertEquals(send(Method.GET, s"/api/articles/$slug/export", ""), (200, note))
        val (mcpStatus, mcp) = send(Method.POST, "/mcp", tool(slug))
        assertEquals(mcpStatus, 200)
        assertNoDiff(toolText(mcp), note)
      }
      val (missing, body) = send(Method.GET, "/api/articles/zr_absent/export", "")
      assertEquals(missing, 404)
      assert(body.contains("Missing"), body)
      assert(send(Method.POST, "/mcp", tool("zr_absent"))._2.contains("\"isError\":true"))
    }
    assertEquals(state.get(), before)

  test("an export includes the extra-query filter and exactly one marked generated block, including an empty corpus"):
    val state = AtomicReference(ResearchState.empty)
    served(TestComposition.owner, state) { send =>
      assertEquals(send(Method.PUT, "/api/articles/zr_tidy", tidy)._1, 200)
      val patched = send(
        Method.PATCH,
        "/api/articles/zr_tidy",
        """{"filter":{"tags":["zr-empty"],"extraQueries":["harbour"]}}"""
      )
      assertEquals(patched._1, 200, patched._2)
      val before = state.get()
      val (status, note) = send(Method.GET, "/api/articles/zr_tidy/export", "")
      assertEquals(status, 200)
      assert(note.contains("filter:\n  tags:\n  - zr-empty\n  extra_queries:\n  - harbour\n---\n"), note)
      assertEquals(
        note.linesIterator.count(_ == "<!-- generated from the article's filter: edits here are not kept -->"),
        1
      )
      assert(note.contains("## Not used\n\n_The filter returns no source._"), note)
      assert(note.contains("further search \"harbour\" → 0"), note)
      assert(note.endsWith("<!-- end of generated sections -->\n"), note)
      assertEquals(state.get(), before)
    }

  test("exports require research.read on REST and MCP"):
    served(TestComposition.reader, AtomicReference(ResearchState.empty)) { send =>
      assertEquals(send(Method.GET, "/api/articles/zr_tidy/export", "")._1, 403)
      val (status, body) = send(Method.POST, "/mcp", tool("zr_tidy"))
      assertEquals(status, 200)
      assert(body.contains("\"code\":-32601") && body.contains("Unknown tool: export_article"), body)
    }
