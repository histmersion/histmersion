package com.histmersion
package server.views

import api.data.diagnostics.{AboutOperations, AboutView}
import api.data.storage.StorageReport
import domain.kernel.principal.Principal
import domain.research.articles.{ArticleService, ResearchState}
import server.TestComposition
import util.database.SharedState
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.nio.charset.StandardCharsets.UTF_8

final class AboutViewSuite extends FunSuite:
  private def oracle: Json =
    val input = getClass.getResourceAsStream("/oracle/data/storage.txt")
    try readFromString[Json](String(input.readAllBytes(), UTF_8))(using JsonCodec.jsonValueCodec)
    finally input.close()

  private def keys(json: Option[Json]): Vector[String] =
    json.flatMap(_.asObject).map(_.keys.toVector.sorted).getOrElse(Vector.empty)

  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))

  private def served[A](state: SharedState[ResearchState])(work: ((Method, String, String) => String) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(
      "histmersion { server { port = 8000 } }",
      Vector(loopback),
      TestComposition.owner,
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
          basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .body(body)
            .send(client)
            .body
            .merge
        )
      finally client.close()
    }

  test("GET /api/about answers master's counts, jobs and storage parts, counted through the owners"):
    served(SharedState(ResearchState.empty)) { send =>
      val article = """{"title":"The walls","kind":"concept","body":"## Walls\n\nThe walls rose.\n"}"""
      val _ = send(Method.PUT, "/api/articles/zr_walls", article)
      val about = readFromString[Json](send(Method.GET, "/api/about", ""))(using JsonCodec.jsonValueCodec)
      val expected = oracle
      Vector("counts", "jobs", "storage").foreach { part =>
        assertEquals(keys(field(about, part)), keys(field(expected, part)), part)
      }
      val counts = readFromString[AboutView.About](send(Method.GET, "/api/about", "")).counts
      assertEquals(counts.map(_.articles), Some(AboutView.About.CorpusCounts.Count(1L)))
      assertEquals(counts.map(_.sources), Some(AboutView.About.CorpusCounts.Count(0L)))
      val storage = field(about, "storage").getOrElse(fail("no storage part"))
      val database = field(storage, "entries").flatMap(_.asArray).flatMap(_.headOption)
      val original = field(expected, "storage").flatMap(field(_, "entries")).flatMap(_.asArray).flatMap(_.headOption)
      assertEquals(keys(database), keys(original))
      assertEquals(database.flatMap(field(_, "key")), original.flatMap(field(_, "key")))
      assertEquals(database.flatMap(field(_, "label")), original.flatMap(field(_, "label")))
      assertEquals(database.flatMap(field(_, "shrink")), original.flatMap(field(_, "shrink")))
      assertEquals(
        field(storage, "lowFreeBytes"),
        field(expected, "storage").flatMap(field(_, "lowFreeBytes"))
      )
    }

  test("a caller without settings.read sees the instance but neither counts nor a measured storage"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition =
      TestComposition("histmersion { server { port = 8000 } }", Vector(loopback), TestComposition.owner).composition
    val answer = composition.aboutHandlers
      .answer(AboutOperations.Read, (), Principal.Anonymous)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(answer.counts, None)
    assertEquals(answer.storage.entries, Vector.empty)
    assertEquals(answer.storage.measuredAt, None)
    val owner = composition.aboutHandlers
      .answer(AboutOperations.Read, (), Principal.Local)
      .fold(problems => fail(problems.toString), identity)
    val first = owner.storage.entries.headOption.map(_.key)
    assertEquals(first, Some(StorageReport.Entry.Key("database")))
    val rendered = AboutOperations.markdown(AboutOperations.Read, (), owner).toString
    assert(rendered.contains("## Storage"), rendered)
