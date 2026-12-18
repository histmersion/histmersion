package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class AutomationOperationsReplaySuite extends FunSuite:
  import AutomationOperationsReplaySuite.*

  private def captured: Vector[Exchange] =
    val capture = AutomationCapture.open("operations/")
    capture.events
      .filter(event => DataOracle.text(event, "kind") == "operation")
      .map { event =>
        val asked = capture.expand(DataOracle.field(event, "input"))
        Exchange(
          index = AutomationCapture.number(event, "index"),
          method = DataOracle.text(asked, "method"),
          path = DataOracle.text(asked, "path"),
          body = DataOracle.text(asked, "body"),
          status = AutomationCapture.number(asked, "status"),
          response = DataOracle.field(asked, "response").asString.getOrElse(fail("a response is text"))
        )
      }

  private def replayed(exchanges: Vector[Exchange]): Vector[(Int, String)] =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        exchanges.map { exchange =>
          val uri = Uri.unsafeParse(s"http://127.0.0.1:${binding.port}${exchange.path}")
          val request = basicRequest.method(Method.unsafeApply(exchange.method), uri)
          val sent =
            if exchange.body.isEmpty then request
            else request.header("Content-Type", "application/json").body(exchange.body)
          val response = sent.send(client)
          (response.code.code, response.body.merge)
        }
      finally client.close()
    }

  test("master's 23 goal, queue and agent-state requests of the M9 operations capture answer master's records"):
    val exchanges = captured
    assertEquals(exchanges.map(_.index), Vector.range(0, 23).map(step => 4 + step * 5))
    assertEquals(
      exchanges.map(exchange => exchange.path.split('/').take(3).mkString("/")).distinct,
      Vector("/api/goals", "/api/queue", "/api/agent-state")
    )
    val answers = replayed(exchanges)
    exchanges.zip(answers).foreach { (master, next) =>
      assertEquals(next._1, expectedStatus(master), s"event ${master.index}: ${next._2}")
      if master.status == 200 then
        assertEquals(comparable(DataOracle.json(next._2)), comparable(DataOracle.json(master.response)))
        timestamps(DataOracle.json(next._2)).foreach(at => assertEquals(at, stamped, s"event ${master.index}"))
    }

object AutomationOperationsReplaySuite:
  final case class Exchange(index: Int, method: String, path: String, body: String, status: Int, response: String)

  def expectedStatus(master: Exchange): Int =
    if master.index == notJson then 400 else master.status

  private def notJson: Int = 74

  private def stamped: Json = Json.fromString(TestComposition.clock.instant().toString)

  private def times: Set[String] = Set("updatedAt", "createdAt", "doneAt")

  def comparable(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.fromJsonObject(
        JsonObject.fromIterable(
          fields.fields
            .filterNot((_, entry) => entry.isNull)
            .map((name, entry) => name -> (if times(name) then Json.fromString("<time>") else comparable(entry)))
            .sortBy(_._1)
        )
      )
    case Json.Arr(values) => Json.fromValues(values.map(comparable))
    case other            => other

  def timestamps(value: Json): Vector[Json] = value match
    case Json.Obj(fields) =>
      fields.fields
        .flatMap((name, entry) =>
          if !times(name) then timestamps(entry) else if entry.isNull then Vector.empty else Vector(entry)
        )
        .toVector
    case Json.Arr(values) => values.toVector.flatMap(timestamps)
    case _                => Vector.empty
