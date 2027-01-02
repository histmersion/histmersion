package com.histmersion
package server.views

import domain.kernel.creator.Creator
import domain.research.articles.{Article, ArticleService, ResearchState, Slug}
import server.{OracleAnswer, ResearchOracle, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class ArticlePutSuite extends FunSuite:
  private def alpha: String =
    """{"title":"The Walls of Zrtown","authors":["Zrauthor, Ann","Zrwriter, Bo"],"year":1990,"status":"current"}"""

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

  private def step(heading: String): ResearchOracle.Capture =
    ResearchOracle.captures
      .find(capture => capture.database == "art" && capture.step == heading)
      .getOrElse(fail(s"no capture $heading"))

  private def answer(heading: String): String =
    ResearchOracle.ledger
      .find(entry => entry.block.file == "articles" && entry.block.heading == s"== $heading")
      .getOrElse(fail(s"no oracle step $heading"))
      .block
      .body

  private def unidentified(answer: String): String =
    val (status, body) = answer.splitAt(4)
    readFromString(body)(using JsonCodec.jsonValueCodec) match
      case Json.Obj(fields) =>
        val kept = fields.fields.map {
          case ("article", Json.Obj(row)) =>
            "article" -> Json.Obj(JsonObject(row.fields.filterNot((key, _) => key == "uid")))
          case other => other
        }
        status + OracleAnswer.laidOut(OracleAnswer.sorted(Json.Obj(JsonObject(kept))))
      case _ => fail(s"no JSON object in $answer")

  private def toolText(body: String): String =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    readFromString(payload.drop(payload.indexOf('{')))(using JsonCodec.jsonValueCodec).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(fail(s"no MCP text in $body"))

  test("put messy answers master's view, its attribution included, but for the uid; the article, its links stored"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      assert(send(Method.PUT, "/api/sources/zralpha1990_walls", alpha).startsWith("200 "))
      val put = step("put messy (formatting to repair)")
      val written = send(Method.PUT, put.path, put.body)
      assertNoDiff(unidentified(written), unidentified(answer("put messy (formatting to repair)")))
    }
    val stored = state.get()
    assertEquals(
      stored.articles.get(Slug("zr_messy")).map(_.creator),
      Some(Creator.Unattributed(Creator.Surface.Rest))
    )
    assertEquals(stored.articles.keySet, Set(Slug("zr_messy")))
    assertEquals(
      stored.links,
      Set(Article.Link(Slug("zr_messy"), Article.Link.Kind.Source, Article.Target("zralpha1990_walls")))
    )
    assertEquals(stored.versions, Vector.empty)

  test("put again replaces the article and keeps the replaced body as a version"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      val put = step("put messy (formatting to repair)")
      assert(send(Method.PUT, put.path, put.body).startsWith("200 "))
      val uid = state.get().articles.get(Slug("zr_messy")).map(_.uid)
      val again = send(Method.PUT, put.path, """{"title":"Tidy","kind":"concept","body":"## Overview\n\nTidy.\n"}""")
      assert(again.startsWith("200 ") && again.contains("\"Tidy\""), again)
      assertEquals(state.get().articles.get(Slug("zr_messy")).map(_.uid), uid)
    }
    assertEquals(state.get().versions.map(_.version.slug), Vector(Slug("zr_messy")))
    assertEquals(state.get().links, Set.empty[Article.Link])

  test("put_article over MCP answers master's Markdown, its unnamed MCP attribution line included"):
    served(TestResearchDefaults.owner, SharedState(ResearchState.empty)) { send =>
      assert(send(Method.PUT, "/api/sources/zralpha1990_walls", alpha).startsWith("200 "))
      val call = step("tool put_article (a culture)")
      val answered = send(Method.POST, "/mcp", call.body.replace("\"article\":", "\"body\":"))
      assertNoDiff(
        OracleAnswer(Map.empty).tool(toolText(answered.drop(4))),
        answer("tool put_article (a culture)")
      )
    }

  test("each refused put answers master's status and writes nothing"):
    val state = SharedState(ResearchState.empty)
    served(TestResearchDefaults.owner, state) { send =>
      Vector(
        "put refused: a bad slug",
        "put refused: a bad kind",
        "put refused: an unknown key",
        "put refused: a reason for no citekey",
        "put refused: an overlong reason",
        "put refused: strict, a formatting error"
      ).foreach { heading =>
        val put = step(heading)
        assertEquals(send(Method.PUT, put.path, put.body).take(4), answer(heading).take(4), heading)
      }
      val call = step("tool put_article refused (an unknown key)")
      val refused = send(Method.POST, "/mcp", call.body.replace("\"article\":", "\"body\":"))
      assert(refused.startsWith("200 ") && refused.contains("\"isError\" : true"), refused)
      assert(refused.contains("nope"), refused)
      assert(!refused.contains("-32602"), refused)
    }
    assertEquals(state.get(), ResearchState.empty)

  test("a put needs research.write: a reader and a reader of the research are refused and nothing is written"):
    val state = SharedState(ResearchState.empty)
    val put = step("put messy (formatting to repair)")
    Vector(TestResearchDefaults.reader, TestResearchDefaults.researcher).foreach { role =>
      served(role, state) { send =>
        assert(send(Method.PUT, put.path, put.body).startsWith("403 "), role.toString)
      }
    }
    assertEquals(state.get(), ResearchState.empty)
