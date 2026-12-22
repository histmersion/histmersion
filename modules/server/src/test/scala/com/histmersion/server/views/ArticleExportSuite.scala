package com.histmersion
package server.views

import api.kernel.operation.Command
import api.research.articles.ArticleOperations
import domain.research.articles.{Article, ArticleService, ResearchState, Slug}
import kernel.boundary.json.NewtypeJson.given
import server.TestComposition
import util.database.SharedState
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class ArticleExportSuite extends FunSuite:
  test("the live command catalogue includes the operations required by the file projections"):
    served(TestComposition.owner, SharedState(ResearchState.empty)) { send =>
      val (status, body) = send(Method.GET, "/api/commands", "")
      assertEquals(status, 200)
      val listing = readFromString[Command.Listing](body)
      Vector(
        ArticleOperations.command(ArticleOperations.Slugs),
        ArticleOperations.command(ArticleOperations.GetArticle),
        ArticleOperations.command(ArticleOperations.LintArticle),
        ArticleOperations.command(ArticleOperations.ImportArticle),
        ArticleOperations.command(ArticleOperations.NotePlacement)
      ).foreach(command => assert(listing.commands.exists(_.words == command.words)))
      val exported = listing.commands
        .find(_.words == ArticleOperations.words(ArticleOperations.ExportArticle))
        .getOrElse(fail("no export"))
      assertEquals(exported.projection, ArticleOperations.projection(ArticleOperations.ExportArticle))
    }

  test("note placement reads the server-parsed slug and kind without writing or changing import answers"):
    val state = SharedState(ResearchState.empty)
    served(TestComposition.owner, state) { send =>
      val note = "---\nslug: >-\n  zr_projection\ntype: 'myth'\n---\n\n## Overview\n\nA note.\n"
      val basic =
        """{"text":TEXT,"slug":"filename","kind":"concept","force":true}""".replace("TEXT", writeToString(note))
      val ordinary = send(Method.POST, "/api/articles/import", basic)
      assertEquals(ordinary._1, 200, ordinary._2)
      assertEquals(readFromString(ordinary._2)(using JsonCodec.jsonValueCodec).asObject.flatMap(_("placement")), None)
      val before = state.get()
      val projected = send(Method.POST, "/api/articles/note-placement", basic)
      assertEquals(projected._1, 200, projected._2)
      val placement =
        readFromString(projected._2)(using JsonCodec.jsonValueCodec).asObject.getOrElse(fail(projected._2))
      assertEquals(placement("slug").flatMap(_.asString), Some("zr_projection"))
      assertEquals(placement("kind").flatMap(_.asString), Some("myth"))
      assertEquals(state.get(), before)
    }

  private def served[A](role: Roles.Name, state: SharedState[ResearchState])(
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
    val state = SharedState(ResearchState.empty)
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
    val state = SharedState(ResearchState.empty)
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
    served(TestComposition.reader, SharedState(ResearchState.empty)) { send =>
      assertEquals(send(Method.GET, "/api/articles/zr_tidy/export", "")._1, 403)
      val (status, body) = send(Method.POST, "/mcp", tool("zr_tidy"))
      assertEquals(status, 200)
      assert(body.contains("\"code\":-32601") && body.contains("Unknown tool: export_article"), body)
    }

  test("note imports respect stale, force, strict and old-slug rules and preserve state on refusal"):
    val state = SharedState(ResearchState.empty)
    served(TestComposition.owner, state) { send =>
      assertEquals(send(Method.PUT, "/api/articles/zr_tidy", tidy)._1, 200)
      val note = send(Method.GET, "/api/articles/zr_tidy/export", "")._2
      val before = state.get()
      def imported(text: String, force: Boolean, strict: Boolean): (Int, String) =
        send(
          Method.POST,
          "/api/articles/import",
          s"""{"text":${writeToString(text)},"mtime":0,"force":$force,"strict":$strict}"""
        )
      val stale = imported(note, force = false, strict = true)
      assertEquals(stale._1, 200, stale._2)
      assert(stale._2.contains("\"imported\":0") && stale._2.contains("zr_tidy"), stale._2)
      assertEquals(state.get(), before)
      assertEquals(imported(note, force = true, strict = true)._1, 200)
      assertEquals(state.get().versions.size, before.versions.size + 1)
      val malformed = note.replace("Tidy words here.", "A broken [[zr_missing] link.")
      val written = state.get()
      val refused = imported(malformed, force = true, strict = true)
      assertEquals(refused._1, 400, refused._2)
      assertEquals(state.get(), written)
      assertEquals(imported(malformed, force = false, strict = true)._1, 200)
      assertEquals(state.get(), written)
      assertEquals(imported(malformed, force = true, strict = false)._1, 200)
      assertEquals(send(Method.POST, "/api/articles/zr_tidy/rename", """{"to":"zr_final"}""")._1, 200)
      val renamed = state.get()
      assertEquals(imported(note, force = true, strict = false)._1, 400)
      assertEquals(state.get(), renamed)
      assertEquals(send(Method.POST, "/api/articles/import", """{"text":"prose"}""")._1, 400)
      val unknown = send(
        Method.POST,
        "/api/articles/import",
        """{"text":"---\nslug: zr_extra\n---\n\nValid prose.","surprise":true}"""
      )
      assertEquals(unknown._1, 400, unknown._2)
      assert(unknown._2.contains("surprise"), unknown._2)
      assertEquals(state.get(), renamed)
      val fresh = imported(
        "---\nslug: zr_imported\ntype: concept\ntitle: Imported\n---\n\n## Overview\n\nImported words.\n",
        force = false,
        strict = true
      )
      assertEquals(fresh._1, 200, fresh._2)
      assert(fresh._2.contains("\"imported\":1"), fresh._2)
      val created = state.get().articles.values.find(_.title == Article.Title("Imported")).getOrElse(fail(fresh._2))
      assertEquals(created.slug, Slug("zr_imported"))
      assertEquals(state.get().articles.size, renamed.articles.size + 1)
    }
    served(TestComposition.researcher, state) { send =>
      assertEquals(send(Method.POST, "/api/articles/import", """{"text":"---\nslug: refused\n---\n"}""")._1, 403)
    }
