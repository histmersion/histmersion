package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.library.acquisition.Worklist
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.time.Instant
import munit.FunSuite
import scala.io.Source
import scala.util.Try
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.model.Method
import sttp.tapir.server.netty.sync.NettySyncServer

final class AcquireOracleReplaySuite extends FunSuite:
  private def oracle: Vector[(String, String)] =
    val source = Source.fromResource("oracle/acquisition/acquire.txt")
    try
      source.mkString.split("(?m)^== ").toVector.drop(1).map { part =>
        val lines = part.linesIterator.toVector
        lines.headOption.getOrElse(fail("step name")) -> lines.drop(1).mkString("\n")
      }
    finally source.close()

  private def normalized(json: Json): Json = json match
    case Json.Str(text) if Try(Instant.parse(text)).isSuccess => Json.Str("TS")
    case Json.Arr(values)                                     => Json.Arr(values.map(normalized))
    case Json.Obj(fields)                                     =>
      Json.obj(fields.fields.map((key, value) => key -> normalized(value)).sortBy((key, _) => key)*)
    case Json.Null | Json.Bool(_) | Json.Num(_) | Json.Str(_) => json

  private def intendedCreator(json: Json): Json = json match
    case Json.Obj(fields) =>
      Json.Obj(fields.mapValues {
        case Json.Obj(creator) if creator("kind").flatMap(_.asString).contains("manual") =>
          Json.obj(creator.fields.map((key, value) => key -> (if key == "surface" then Json.Null else value))*)
        case other => other
      })
    case Json.Null | Json.Bool(_) | Json.Num(_) | Json.Str(_) | Json.Arr(_) => json

  test("the supported queue writes replay master's unchanged acquire oracle, with named wire differences"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("network"))
    val composition =
      TestComposition("histmersion { server { port = 8000 } }", Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val served = composition.endpoints.toList
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    Vector(Worklist.Text("First synthetic prerequisite"), Worklist.Text("Second synthetic prerequisite")).foreach {
      text =>
        val _ = composition.worklist
          .add(
            Worklist
              .Added(text, None, Worklist.Status.Open, None, None, None, None, Creator.Manual(Creator.Part.Unrecorded))
          )
          .getOrElse(fail("seed"))
    }
    val writes = Vector(
      ("acquire add (an open copy)", Method.POST, "acquire", "{\"text\":\"Get 10.5555/zq.open2\"}"),
      ("acquire add (held already)", Method.POST, "acquire", "{\"text\":\"Have we 10.5555/zq.open?\"}"),
      ("acquire add (no legal copy)", Method.POST, "acquire", "{\"text\":\"Get 10.5555/zq.ref1\"}"),
      (
        "acquire add (no copy)",
        Method.POST,
        "acquire",
        "{\"text\":\"Wanted: doi:10.5555/zq.closed\",\"topic\":\"zq\"}"
      ),
      ("acquire add (to remove)", Method.POST, "acquire", "{\"text\":\"Remove me (zq)\"}"),
      ("acquire add (to close by hand)", Method.POST, "acquire", "{\"text\":\"A Zq atlas (buy)\"}"),
      ("acquire add (blank)", Method.POST, "acquire", "{\"text\":\" \"}"),
      ("acquire done", Method.PATCH, "8", "{\"status\":\"done\",\"reason\":\"bought\"}"),
      ("acquire rm", Method.DELETE, "7", "{}"),
      ("acquire rm (again)", Method.DELETE, "7", "{}")
    )
    val expected = oracle.toMap
    Scope.supervised {
      val binding = summon[Scope].lending(
        NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start()
      )
      val backend = DefaultSyncBackend()
      try
        writes.foreach { (name, method, path, body) =>
          val response = basicRequest
            .method(method, uri"http://127.0.0.1:${binding.port}/api/queue/$path")
            .contentType("application/json")
            .body(body)
            .send(backend)
          val actual = normalized(readFromString[Json](response.body.fold(identity, identity)))
          val recorded = expected.getOrElse(name, fail(name))
          assertEquals(response.code.code, recorded.take(3).toInt, name)
          if response.code.code == 200 then
            assertEquals(actual, normalized(intendedCreator(readFromString[Json](recorded.drop(4)))), name)
          else
            assert(actual.asObject.flatMap(_("outcome")).flatMap(_.asString).isDefined, name)
            assert(actual.asObject.flatMap(_("problems")).flatMap(_.asArray).exists(_.nonEmpty), name)
        }
      finally backend.close()
    }

  test("every remaining oracle step is named as blocked, rather than counted as replayed"):
    val replayed = Set(
      "acquire add (an open copy)",
      "acquire add (held already)",
      "acquire add (no legal copy)",
      "acquire add (no copy)",
      "acquire add (to remove)",
      "acquire add (to close by hand)",
      "acquire add (blank)",
      "acquire done",
      "acquire rm",
      "acquire rm (again)"
    )
    val blocked = Set(
      "acquire list",
      "recheck --dry-run",
      "recheck --id (dry)",
      "recheck",
      "recheck again (nothing due)",
      "acquire list --all (with the checks)",
      "acquire export",
      "about: the re-check",
      "mcp queue acquire",
      "put goal zqa-goal",
      "link a query",
      "link a source",
      "candidates (none yet)",
      "sweep --dry-run",
      "sweep",
      "sweep (no such goal)",
      "candidates",
      "candidates --limit 1 --offset 1",
      "mark seen",
      "mark (bad state)",
      "candidates --state seen",
      "candidates --state wrong",
      "sweep again (CORE's budget spent)",
      "about: the upstream quotas",
      "mcp candidates",
      "mcp candidates sweep dry",
      "mcp candidates sweep (no goal)",
      "mcp candidates mark"
    )
    assertEquals(oracle.map(_._1).toSet, replayed ++ blocked)
    assertEquals(replayed.intersect(blocked), Set.empty[String])
