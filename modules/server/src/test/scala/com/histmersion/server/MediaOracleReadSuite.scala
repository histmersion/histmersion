package com.histmersion
package server

import util.database.{Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest}
import sttp.model.Uri

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

import scala.concurrent.duration.Duration

final class MediaOracleReadSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(2, "min")

  private def parsed(body: Vector[Byte]): Json =
    readFromString(String(body.toArray, UTF_8))(using JsonCodec.jsonValueCodec)

  private def header(headers: Vector[Vector[String]], name: String): Option[String] = headers.collectFirst {
    case Vector(key, value) if key.equalsIgnoreCase(name) => value
  }

  private def without(value: Json, fields: Set[String]): Json =
    val found = value.asObject.getOrElse(fail("expected a media record"))
    assert(
      fields.subsetOf(found.keys.toSet),
      s"missing revision/identity fields: ${fields.toVector.sorted.mkString(",")}"
    )
    Json.Obj(JsonObject(found.fields.filterNot((name, _) => fields(name))))

  private def projected(path: String, value: Json): Json =
    if path.matches("/api/sources/[^/]+/assets/[^/]+/detail") then without(value, Set("uid", "revision"))
    else if path.matches("/api/media/[^/]+") && path != "/api/media/facets" then without(value, Set("revision"))
    else if path == "/api/media" then
      val found = value.asObject.getOrElse(fail("expected a media page"))
      Json.Obj(JsonObject(found.fields.map {
        case ("items", Json.Arr(items)) => "items" -> Json.fromValues(items.map(item => without(item, Set("revision"))))
        case field                      => field
      }))
    else value

  private def timestamps(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map {
        case (key, Json.Str(time)) if key == "createdAt" || key == "retrievedAt" || key == "updatedAt" =>
          key -> Json.fromString(Instant.parse(time).toString)
        case (key, value) => key -> timestamps(value)
      }))
    case Json.Arr(values) => Json.fromValues(values.map(timestamps))
    case other            => other

  private def errors(value: Json): Vector[String] =
    value.asObject
      .flatMap(_("problems"))
      .flatMap(_.asArray)
      .getOrElse(fail("no problem envelope"))
      .map(problem => problem.asObject.flatMap(_("text")).flatMap(_.asString).getOrElse(fail("no problem text")))
      .toVector

  MediaOracle.captures.zipWithIndex.filter((capture, _) => MediaOracle.read(capture)).foreach { (capture, index) =>
    test(s"original HTTP read $index ${capture.request.path}") {
      val suite = s"media_read_$index"
      TestDatabase.scratch(suite, collation = TestDatabase.Collation.Cluster) { settings =>
        TestDatabase.opened(settings, Instance.Holder("media-oracle-read")) { database =>
          val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
          MediaOracle.restore(suite, capture.checkpoint)
          val expected = MediaOracle.checked(capture.response.body)
          MediaOracleServer.served(database) { (client, port) =>
            val response = basicRequest
              .get(Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}"))
              .response(asByteArrayAlways)
              .send(client)
            assertEquals(response.code.code, capture.response.status)
            val actual = response.body.toVector
            val headers = Vector("Content-Type", "Cache-Control") ++ Option.when(
              capture.request.path.startsWith("/api/tiles/media/")
            )("ETag")
            headers.foreach { name =>
              assertEquals(response.header(name), header(capture.response.headers, name), name)
            }
            if header(capture.response.headers, "Content-Type").exists(_.startsWith("application/json")) then
              val before = parsed(expected)
              val after = parsed(actual)
              if capture.request.path.startsWith("/api/tiles/media/12/") then
                assertEquals(errors(before), Vector("zoom 12 is outside 0..11"))
                assertEquals(
                  after,
                  readFromString[Json](
                    """{"outcome":"Usage","problems":[{"group":"maptiles","case":"ZoomWithin","text":"tile zoom 12 must be between 0 and 11"}]}"""
                  )(using JsonCodec.jsonValueCodec)
                )
              else if capture.response.status >= 400 then assertEquals(errors(after), errors(before))
              else
                val path = capture.request.path.takeWhile(_ != '?')
                val normal = OracleAnswer.sorted(timestamps(projected(path, after)))
                val original = OracleAnswer.sorted(timestamps(before))
                assertNoDiff(
                  writeToString(normal)(using JsonCodec.jsonValueCodec),
                  writeToString(original)(using JsonCodec.jsonValueCodec)
                )
            else if capture.request.path.startsWith("/api/tiles/media/") then
              assert(
                CapturedTileOrder.verdict(next = actual, master = expected).nonEmpty,
                clues(CapturedTileOrder.decoded(actual), CapturedTileOrder.decoded(expected))
              )
            else assertEquals(actual, expected)
          }
        }
      }
    }
  }
