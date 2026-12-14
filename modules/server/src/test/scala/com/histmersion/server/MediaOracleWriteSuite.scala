package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest}
import sttp.model.{Method, Uri}

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.DriverManager
import java.time.{Clock, Instant, ZoneOffset}

import scala.concurrent.duration.Duration

final class MediaOracleWriteSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(3, "min")

  private def parsed(body: Vector[Byte]): Json =
    readFromString(String(body.toArray, UTF_8))(using JsonCodec.jsonValueCodec)

  private def encoded(value: Json): String = writeToString(value)(using JsonCodec.jsonValueCodec)

  private def text(value: Json, name: String): Json =
    value.asObject.flatMap(_(name)).getOrElse(fail(s"missing fixture field $name"))

  private def errors(value: Json): Vector[Json] =
    text(value, "problems").asArray.getOrElse(fail("no problem array")).map(problem => text(problem, "text")).toVector

  private def without(value: Json, fields: Set[String]): Json =
    val record = value.asObject.getOrElse(fail("no figure metadata"))
    assert(fields.subsetOf(record.keys.toSet))
    Json.Obj(JsonObject(record.fields.filterNot((name, _) => fields(name))))

  private def sql(settings: DatabaseSettings, statement: String): String =
    val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
    try
      val query = connection.createStatement()
      try
        val result = query.executeQuery(statement)
        try
          assert(result.next())
          result.getString(1)
        finally result.close()
      finally query.close()
    finally connection.close()

  private def snapshot(settings: DatabaseSettings, generated: Boolean): Map[String, String] =
    Vector(
      ("assets", "name COLLATE \"C\", uid"),
      ("asset_links", "id"),
      ("media_links", "asset_uid, target_type COLLATE \"C\", target_id COLLATE \"C\", role COLLATE \"C\""),
      ("media_checks", "provider COLLATE \"C\", target_type COLLATE \"C\", target_id COLLATE \"C\""),
      ("sources", "citekey COLLATE \"C\""),
      ("map_changes", "id"),
      ("tombstones", "kind COLLATE \"C\", uid")
    ).map { (table, order) =>
      val record = if generated && table == "assets" then "to_jsonb(t) - 'uid' - 'origin' - 'updated_at'"
      else if generated && table == "sources" then "to_jsonb(t) - 'updated_at'"
      else if generated && table == "map_changes" then "to_jsonb(t) - 'id'"
      else "to_jsonb(t)"
      table -> sql(settings, s"SELECT coalesce(jsonb_agg($record ORDER BY $order),'[]'::jsonb)::text FROM $table t")
    }.toMap

  private def touches(settings: DatabaseSettings): String = sql(
    settings,
    "SELECT jsonb_agg(updated_at ORDER BY citekey COLLATE \"C\")::text FROM sources"
  )

  private def immutable(settings: DatabaseSettings): String = sql(
    settings,
    "SELECT jsonb_agg(to_jsonb(t) - 'kind' - 'caption' - 'license' - 'geom' - 'period' - 'updated_at' ORDER BY name COLLATE \"C\",uid)::text FROM assets t"
  )

  test("the original nine source writes match their answers and final rows and every refusal rolls back"):
    val captures = MediaOracle.captures
    val sequence = captures.slice(4, 13)
    assertEquals(sequence.size, 9)
    val expected = TestDatabase.scratch("media_write_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-write-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        captures.slice(4, 14).map { capture =>
          MediaOracle.restore("media_write_expected", capture.checkpoint)
          snapshot(settings, generated = true) -> touches(settings)
        }
      }
    }
    TestDatabase.scratch("media_write_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-write-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_write_replay", sequence.headOption.getOrElse(fail("no sequence")).checkpoint)
        assertEquals(sql(settings, "SELECT count(*)::text FROM assets"), "0")
        val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
        MediaOracleServer.served(database, clock = clock) { (client, port) =>
          def send(method: String, path: String, body: String): (Int, Vector[Byte]) =
            val response = basicRequest
              .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
              .header("Content-Type", "application/json")
              .body(body)
              .response(asByteArrayAlways)
              .send(client)
            response.code.code -> response.body.toVector
          var retained = Option.empty[String]
          sequence.zipWithIndex.foreach { (capture, index) =>
            val asked = parsed(MediaOracle.checked(capture.request.body))
            val method = capture.request.method
            val path = capture.request.path
            assert(method == "POST" || method == "PATCH")
            assert(path.startsWith("/api/sources/zqfig2001_tell/assets"))
            val body = if method == "PATCH" then
              val (status, current) = send(method = "GET", path = s"$path/detail", body = "")
              val revision = if status == 200 then text(parsed(current), "revision") else Json.fromInt(0)
              Json.Obj(JsonObject(asked.asObject.getOrElse(fail("no patch")).fields :+ ("revision" -> revision)))
            else asked
            val before = snapshot(settings, generated = false)
            val beforeTouch = touches(settings)
            val (status, response) = send(method = method, path = path, body = encoded(body))
            assertEquals(status, capture.response.status, s"original write ${index + 4}")
            val original = parsed(MediaOracle.checked(capture.response.body))
            val actual = parsed(response)
            if status >= 400 then
              assertEquals(errors(actual), errors(original))
              assertEquals(snapshot(settings, generated = false), before)
            else
              val projected = if method == "PATCH" then without(actual, Set("uid", "revision")) else actual
              assertNoDiff(encoded(OracleAnswer.sorted(projected)), encoded(OracleAnswer.sorted(original)))
            if index == 0 then retained = Some(immutable(settings))
            retained.foreach(previous => assertEquals(immutable(settings), previous))
            val originalBefore = expected.lift(index).getOrElse(fail("no original pre-write state"))
            val originalAfter = expected.lift(index + 1).getOrElse(fail("no original post-write state"))
            assertEquals(snapshot(settings, generated = true), originalAfter._1, s"original stored write ${index + 4}")
            assertEquals(
              touches(settings) != beforeTouch,
              originalAfter._2 != originalBefore._2,
              s"source touch ${index + 4}"
            )
          }
        }
        assertEquals(snapshot(settings, generated = true), expected.lastOption.getOrElse(fail("no final state"))._1)
      }
    }
