package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.basicRequest
import sttp.model.{Method, Uri}

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.DriverManager

import scala.concurrent.duration.Duration

final class MediaLicenceReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(3, "min")

  private def snapshot(settings: DatabaseSettings): Vector[Json] =
    val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
    try
      Vector(
        "SELECT coalesce(jsonb_agg(to_jsonb(a) - 'updated_at' ORDER BY uid), '[]'::jsonb)::text FROM assets a",
        "SELECT coalesce(jsonb_agg(to_jsonb(s) ORDER BY citekey COLLATE \"C\"), '[]'::jsonb)::text FROM sources s",
        "SELECT coalesce(jsonb_agg(to_jsonb(l) ORDER BY id), '[]'::jsonb)::text FROM asset_links l",
        "SELECT coalesce(jsonb_agg(to_jsonb(l) ORDER BY asset_uid, target_type COLLATE \"C\", target_id COLLATE \"C\", role COLLATE \"C\"), '[]'::jsonb)::text FROM media_links l",
        "SELECT coalesce(jsonb_agg(to_jsonb(c) ORDER BY provider COLLATE \"C\", target_type COLLATE \"C\", target_id COLLATE \"C\"), '[]'::jsonb)::text FROM media_checks c",
        "SELECT count(*)::text FROM map_changes"
      ).map { sql =>
        val query = connection.createStatement()
        try
          val result = query.executeQuery(sql)
          try
            assert(result.next())
            readFromString(result.getString(1))(using JsonCodec.jsonValueCodec)
          finally result.close()
        finally query.close()
      }
    finally connection.close()

  private def encoded(value: Json): String = writeToString(OracleAnswer.sorted(value))(using JsonCodec.jsonValueCodec)

  test("the original licence preview and apply match their HTTP answers and actual final rows"):
    val captures = MediaOracle.captures
    val start =
      captures.indexWhere(capture => capture.database == "med" && capture.request.path == "/api/media/fill-licences")
    assert(start >= 0)
    val sequence = captures.slice(start, start + 2)
    assertEquals(
      sequence.map(_.request.path),
      Vector("/api/media/fill-licences", "/api/media/fill-licences?apply=true")
    )
    val expected = TestDatabase.scratch("media_licences_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-licences-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        captures.slice(start, start + 3).map { capture =>
          MediaOracle.restore("media_licences_expected", capture.checkpoint)
          snapshot(settings)
        }
      }
    }
    TestDatabase.scratch("media_licences_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-licences-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_licences_replay", sequence.head.checkpoint)
        assertEquals(snapshot(settings), expected.head)
        MediaOracleServer.served(database) { (client, port) =>
          sequence.zipWithIndex.foreach { (capture, index) =>
            val response = basicRequest
              .method(Method(capture.request.method), Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}"))
              .header("Content-Type", "application/json")
              .send(client)
            assertEquals(response.code.code, capture.response.status)
            val actual = readFromString(response.body.merge)(using JsonCodec.jsonValueCodec)
            val original = readFromString(String(MediaOracle.checked(capture.response.body).toArray, UTF_8))(using
              JsonCodec.jsonValueCodec
            )
            assertNoDiff(encoded(actual), encoded(original))
            assertEquals(snapshot(settings), expected(index + 1))
          }
          val preview =
            basicRequest.post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/media/fill-licences")).send(client)
          assertEquals(preview.code.code, 200)
          val invalid = basicRequest
            .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/media/fill-licences?apply=invalid"))
            .send(client)
          assertEquals(invalid.code.code, 400)
          val applied = basicRequest
            .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/media/fill-licences?apply=true"))
            .send(client)
          assertEquals(applied.code.code, 200)
        }
        val before = snapshot(settings)
        MediaOracleServer.served(database, role = TestComposition.reader) { (client, port) =>
          sequence.foreach { capture =>
            val response =
              basicRequest.post(Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}")).send(client)
            assertEquals(response.code.code, 403)
          }
        }
        assertEquals(snapshot(settings), before)
      }
    }
