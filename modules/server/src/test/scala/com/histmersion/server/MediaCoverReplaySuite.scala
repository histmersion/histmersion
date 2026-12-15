package com.histmersion
package server

import domain.kernel.problem.Problems
import domain.media.assets.{Bytes, Mime, Name, NewFigure}
import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.basicRequest
import sttp.model.{Method, Uri}

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.Duration

final class MediaCoverReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(3, "min")

  private def parsed(body: String): Json = readFromString(body)(using JsonCodec.jsonValueCodec)
  private def encoded(value: Json): String = writeToString(OracleAnswer.sorted(value))(using JsonCodec.jsonValueCodec)
  private def field(value: Json, name: String): Json = value.asObject.flatMap(_(name)).getOrElse(fail(s"no $name"))
  private def errors(value: Json): Vector[Json] =
    field(value, "problems").asArray.toVector.flatten.map(problem => field(problem, "text")).toVector

  private def snapshot(settings: DatabaseSettings): Vector[Json] =
    val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
    try
      Vector(
        "SELECT coalesce(jsonb_agg(to_jsonb(a) - 'uid' - 'origin' - 'updated_at' - 'retrieved_at' - 'created_at' ORDER BY provider COLLATE \"C\" NULLS FIRST, provider_key COLLATE \"C\" NULLS FIRST, name COLLATE \"C\", uid), '[]'::jsonb)::text FROM assets a",
        "SELECT coalesce(jsonb_agg(to_jsonb(s) ORDER BY citekey COLLATE \"C\"), '[]'::jsonb)::text FROM sources s",
        "SELECT coalesce(jsonb_agg(to_jsonb(l) ORDER BY id), '[]'::jsonb)::text FROM asset_links l",
        "SELECT coalesce(jsonb_agg(to_jsonb(l) - 'created_at' ORDER BY asset_uid, target_type COLLATE \"C\", target_id COLLATE \"C\", role COLLATE \"C\"), '[]'::jsonb)::text FROM media_links l",
        "SELECT coalesce(jsonb_agg(to_jsonb(c) ORDER BY provider COLLATE \"C\", target_type COLLATE \"C\", target_id COLLATE \"C\"), '[]'::jsonb)::text FROM media_checks c",
        "SELECT count(*)::text FROM map_changes"
      ).map { sql =>
        val query = connection.createStatement()
        try
          val result = query.executeQuery(sql)
          try
            assert(result.next())
            parsed(result.getString(1))
          finally result.close()
        finally query.close()
      }
    finally connection.close()

  test("the original Calibre upload and four refusals match their answers and actual final rows"):
    val captures = MediaOracle.captures
    val start = captures.indexWhere(_.request.path == "/api/media/sources/zqbook1999_ships/cover?key=5")
    assert(start >= 0)
    val sequence = captures.slice(start, start + 5)
    assert(sequence.forall(_.request.method == "PUT"))
    val original = sequence.map(capture => parsed(String(MediaOracle.checked(capture.response.body).toArray, UTF_8)))
    val originalUid = field(original.head, "uid").asString.getOrElse(fail("no original cover uid"))
    val expected = TestDatabase.scratch("media_cover_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-cover-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        captures.slice(start, start + 6).map { capture =>
          MediaOracle.restore("media_cover_expected", capture.checkpoint)
          snapshot(settings)
        }
      }
    }
    TestDatabase.scratch("media_cover_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-cover-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_cover_replay", sequence.head.checkpoint)
        val calls = AtomicInteger(0)
        val thumbnails = new NewFigure.Thumbnails:
          def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
            val _ = calls.incrementAndGet()
            assertEquals(figure.name, Name("cover-5"))
            Right(
              NewFigure(
                figure.name,
                Mime("image/jpeg"),
                Bytes.from(
                  Vector[Byte](0xff.toByte, 0xd8.toByte, 0xff.toByte) ++ "thumb:cover-5:330".getBytes(UTF_8).toVector
                ),
                Some(NewFigure.Width(330)),
                Some(NewFigure.Height(247))
              )
            )
        var storedUid = Option.empty[String]
        MediaOracleServer.served(database, thumbnails = Some(thumbnails)) { (client, port) =>
          sequence.zipWithIndex.foreach { (capture, index) =>
            val before = snapshot(settings)
            val response = basicRequest
              .method(Method(capture.request.method), Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}"))
              .header(
                "Content-Type",
                capture.request.headers
                  .find(_.head.equalsIgnoreCase("content-type"))
                  .map(_(1))
                  .getOrElse("application/octet-stream")
              )
              .body(MediaOracle.checked(capture.request.body).toArray)
              .send(client)
            assertEquals(response.code.code, capture.response.status)
            val actual = parsed(response.body.merge)
            if response.code.code >= 400 then
              assertEquals(errors(actual), errors(original(index)))
              assertEquals(snapshot(settings), before)
            else
              storedUid = field(actual, "uid").asString
              val mapped = parsed(response.body.merge.replace(storedUid.getOrElse(fail("no stored uid")), originalUid))
              val fields = mapped.asObject.getOrElse(fail("no cover answer"))
              val projected =
                Json.Obj(JsonObject(fields.fields.filterNot((key, _) => Set("revision", "retrievedAt")(key))))
              val previous = original(index).asObject.getOrElse(fail("no original answer"))
              val comparable = Json.Obj(JsonObject(previous.fields.filterNot((key, _) => key == "retrievedAt")))
              assertNoDiff(encoded(projected), encoded(comparable))
            val mapped = snapshot(settings).map(value =>
              parsed(encoded(value).replace(storedUid.getOrElse(originalUid), originalUid))
            )
            assertEquals(mapped.map(encoded), expected(index + 1).map(encoded))
          }
        }
        assertEquals(calls.get(), 1)
        val before = snapshot(settings)
        MediaOracleServer.served(database, role = TestComposition.reader) { (client, port) =>
          val response = basicRequest
            .put(Uri.unsafeParse(s"http://127.0.0.1:$port${sequence.head.request.path}"))
            .body(MediaOracle.checked(sequence.head.request.body).toArray)
            .send(client)
          assertEquals(response.code.code, 403)
        }
        assertEquals(snapshot(settings), before)
      }
    }

  test("the original source picture preview, illustration apply and bulk refusal retain their answers and rows"):
    val captures = MediaOracle.captures
    val start = captures.indexWhere(_.request.path == "/api/media/covers")
    assert(start >= 0)
    val sequence = captures.slice(start, start + 3)
    assert(sequence.forall(_.request.path == "/api/media/covers"))
    val expected = TestDatabase.scratch("media_pictures_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-pictures-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        captures.slice(start, start + 4).map { capture =>
          MediaOracle.restore("media_pictures_expected", capture.checkpoint)
          snapshot(settings)
        }
      }
    }
    TestDatabase.scratch("media_pictures_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-pictures-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_pictures_replay", sequence.head.checkpoint)
        MediaOracleServer.served(database) { (client, port) =>
          sequence.zipWithIndex.foreach { (capture, index) =>
            val response = basicRequest
              .post(Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}"))
              .header("Content-Type", "application/json")
              .body(MediaOracle.checked(capture.request.body).toArray)
              .send(client)
            assertEquals(response.code.code, capture.response.status)
            val actual = parsed(response.body.merge)
            val original = parsed(String(MediaOracle.checked(capture.response.body).toArray, UTF_8))
            if response.code.code >= 400 then assertEquals(errors(actual), errors(original))
            else assertNoDiff(encoded(actual), encoded(original))
            assertEquals(snapshot(settings).map(encoded), expected(index + 1).map(encoded))
          }
        }
        MediaOracleServer.served(database, role = TestComposition.reader) { (client, port) =>
          sequence.take(2).foreach { capture =>
            val response = basicRequest
              .post(Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}"))
              .header("Content-Type", "application/json")
              .body(MediaOracle.checked(capture.request.body).toArray)
              .send(client)
            assertEquals(response.code.code, 403)
          }
        }
        assertEquals(snapshot(settings).map(encoded), expected.last.map(encoded))
      }
    }
