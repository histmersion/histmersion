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

final class MediaLinkOracleSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(3, "min")

  private def parsed(body: Vector[Byte]): Json =
    readFromString(String(body.toArray, UTF_8))(using JsonCodec.jsonValueCodec)
  private def encoded(value: Json): String = writeToString(value)(using JsonCodec.jsonValueCodec)
  private def field(value: Json, name: String): Json =
    value.asObject.flatMap(_(name)).getOrElse(fail(s"missing fixture field $name"))

  private def errors(value: Json): Vector[Json] =
    field(value, "problems").asArray.getOrElse(fail("no problem array")).map(problem => field(problem, "text")).toVector

  private def id(value: Json): Long = encoded(field(value, "id")).toLong

  private def identified(value: Json, number: Long): Json =
    Json.Obj(JsonObject(value.asObject.getOrElse(fail("no link object")).fields.map {
      case ("id", _) => "id" -> Json.fromLong(number)
      case entry     => entry
    }))

  private def creatingTool(request: Json): Json =
    val parameters = field(request, "params")
    val arguments = field(parameters, "arguments").asObject.getOrElse(fail("no tool arguments"))
    val body = Json.Obj(JsonObject(arguments.fields.map {
      case ("asset", value) => "assetName" -> value
      case entry            => entry
    }))
    val changed = Json.Obj(JsonObject(parameters.asObject.getOrElse(fail("no tool parameters")).fields.map {
      case ("name", _)      => "name" -> Json.fromString("create_asset_link")
      case ("arguments", _) => "arguments" -> Json.Obj(JsonObject(Vector("body" -> body)))
      case entry            => entry
    }))
    Json.Obj(JsonObject(request.asObject.getOrElse(fail("no tool call")).fields.map {
      case ("params", _) => "params" -> changed
      case entry         => entry
    }))

  private def toolText(response: Json): String =
    val result = field(response, "result")
    val content = field(result, "content").asArray.getOrElse(fail("no tool content"))
    content.map(entry => field(entry, "text").asString.getOrElse(fail("no tool text"))).mkString("\n")

  private def array(document: String): Vector[Json] =
    readFromString(document)(using JsonCodec.jsonValueCodec).asArray.getOrElse(fail("no stored rows")).toVector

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
    Vector("assets", "asset_links", "media_links", "media_checks", "sources", "map_changes", "tombstones").map {
      table =>
        val value = if generated && table == "asset_links" then "to_jsonb(t) - 'id' - 'uid' - 'origin' - 'updated_at'"
        else if generated && table == "tombstones" then "to_jsonb(t) - 'uid' - 'origin' - 'deleted_at'"
        else "to_jsonb(t)"
        val order = table match
          case "asset_links" | "map_changes" => "id"
          case "assets"                      => "uid"
          case "sources"                     => "citekey COLLATE \"C\""
          case "media_links"  => "asset_uid, target_type COLLATE \"C\", target_id COLLATE \"C\", role COLLATE \"C\""
          case "media_checks" => "provider COLLATE \"C\", target_type COLLATE \"C\", target_id COLLATE \"C\""
          case _              => "kind COLLATE \"C\", uid"
        table -> sql(settings, s"SELECT coalesce(jsonb_agg($value ORDER BY $order),'[]'::jsonb)::text FROM $table t")
    }.toMap

  test("original link writes retain answers, ordered rows and owner state; invalid relations refuse before SQL"):
    val captures = MediaOracle.captures
    val sequence = captures.slice(13, 23)
    assertEquals(sequence.size, 10)
    val expected = TestDatabase.scratch("media_link_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-link-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        captures.slice(13, 24).map { capture =>
          MediaOracle.restore("media_link_expected", capture.checkpoint)
          snapshot(settings, generated = true)
        }
      }
    }

    replayHttp(sequence, expected)

  test("the captured MCP link sequence retains wording, creation attribution, stored rows and deletion identity"):
    val captures = MediaOracle.captures
    val sequence = captures.slice(141, 146)
    assertEquals(sequence.size, 5)
    val expected = TestDatabase.scratch("media_tool_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-tool-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        captures.slice(141, 147).map { capture =>
          MediaOracle.restore("media_tool_expected", capture.checkpoint)
          snapshot(settings, generated = true)
        }
      }
    }
    TestDatabase.scratch("media_tool_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-tool-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_tool_replay", sequence.headOption.getOrElse(fail("no sequence")).checkpoint)
        val initial = snapshot(settings, generated = false)
        val survivors =
          sql(settings, "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM asset_links t WHERE id BETWEEN 2 AND 5")
        val originalLinks =
          sql(settings, "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM asset_links t WHERE id BETWEEN 1 AND 5")
        val firstUid = sql(settings, "SELECT uid::text FROM asset_links WHERE id = 1")
        val priorTombstones = array(initial("tombstones"))
        val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
        MediaOracleServer.served(database, clock = clock) { (client, port) =>
          sequence.zipWithIndex.foreach { (capture, index) =>
            val originalRequest = parsed(MediaOracle.checked(capture.request.body))
            val request = if index == 1 then creatingTool(originalRequest) else originalRequest
            val before = snapshot(settings, generated = false)
            val response = basicRequest
              .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/event-stream")
              .body(encoded(request))
              .response(asByteArrayAlways)
              .send(client)
            assertEquals(response.code.code, capture.response.status)
            val original = toolText(parsed(MediaOracle.checked(capture.response.body))).trim
            val actualBody = parsed(response.body.toVector)
            val actual = toolText(actualBody).trim
            if index == 4 then
              assertEquals(actual, original.stripPrefix("_").stripSuffix("_"))
              assertEquals(encoded(field(field(actualBody, "result"), "isError")), "true")
              assertEquals(snapshot(settings, generated = false), before)
            else assertNoDiff(actual, original)
            if index == 0 || index == 2 then assertEquals(snapshot(settings, generated = false), before)
            val stored = snapshot(settings, generated = true)
            assertEquals(
              stored,
              expected.lift(index + 1).getOrElse(fail("no original tool checkpoint")),
              s"original stored tool ${index + 141}"
            )
            Vector("assets", "media_links", "media_checks", "sources", "map_changes").foreach(table =>
              assertEquals(stored(table), initial(table), s"untouched tool owner $table")
            )
            assertEquals(
              sql(
                settings,
                "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM asset_links t WHERE id BETWEEN 2 AND 5"
              ),
              survivors
            )
            if index < 3 then
              assertEquals(
                sql(
                  settings,
                  "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM asset_links t WHERE id BETWEEN 1 AND 5"
                ),
                originalLinks
              )
            val tombstones = array(snapshot(settings, generated = false)("tombstones"))
            priorTombstones.foreach(prior => assert(tombstones.exists(current => encoded(current) == encoded(prior))))
            if index >= 3 then assert(tombstones.exists(row => field(row, "uid").asString.contains(firstUid)))
          }
        }
      }
    }
  test("the original picture bookmark POST retains its native rows, title, target identity and owner state"):
    val captures = MediaOracle.captures
    val capture = captures.lift(33).getOrElse(fail("no original bookmark POST"))
    assertEquals(capture.request.method, "POST")
    assertEquals(capture.request.path, "/api/bookmarks")
    val original = parsed(MediaOracle.checked(capture.response.body))
    assertEquals(field(field(original, "target"), "kind").asString, Some("picture"))
    val projection =
      "SELECT coalesce(jsonb_agg(to_jsonb(t)-'id'-'origin' ORDER BY id),'[]'::jsonb)::text FROM bookmarks t"
    val expected = TestDatabase.scratch("media_bookmark_expected") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-bookmark-expected")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore(
          "media_bookmark_expected",
          captures.lift(34).getOrElse(fail("no bookmark checkpoint")).checkpoint
        )
        sql(settings, projection)
      }
    }
    TestDatabase.scratch("media_bookmark_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-bookmark-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_bookmark_replay", capture.checkpoint)
        assertEquals(sql(settings, "SELECT count(*)::text FROM bookmarks"), "0")
        val initial = snapshot(settings, generated = false)
        val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
        MediaOracleServer.served(database, clock = clock) { (client, port) =>
          val response = basicRequest
            .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/bookmarks"))
            .header("Content-Type", "application/json")
            .body(String(MediaOracle.checked(capture.request.body).toArray, UTF_8))
            .response(asByteArrayAlways)
            .send(client)
          assertEquals(response.code.code, capture.response.status)
          val actual = parsed(response.body.toVector)
          val keys = original.asObject.getOrElse(fail("no original bookmark")).keys.toSet
          assertEquals(actual.asObject.getOrElse(fail("no bookmark response")).keys.toSet, keys)
          keys.foreach { key =>
            if key == "id" then
              val number = field(actual, key).asString.getOrElse(fail("no bookmark id"))
              assertEquals(sql(settings, "SELECT id::text FROM bookmarks"), number)
            else if key == "createdAt" || key == "updatedAt" then
              val before = field(original, key).asString.getOrElse(fail("no original bookmark time"))
              val after = field(actual, key).asString.getOrElse(fail("no bookmark time"))
              assertEquals(Instant.parse(after), Instant.parse(before))
            else
              assertNoDiff(
                encoded(OracleAnswer.sorted(field(actual, key))),
                encoded(OracleAnswer.sorted(field(original, key)))
              )
          }
          assertEquals(sql(settings, projection), expected)
          assertEquals(snapshot(settings, generated = false), initial)
        }
      }
    }

  private def replayHttp(sequence: Vector[MediaOracle.Capture], expected: Vector[Map[String, String]]): Unit =
    TestDatabase.scratch("media_link_replay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-link-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_link_replay", sequence.headOption.getOrElse(fail("no sequence")).checkpoint)
        assertEquals(sql(settings, "SELECT count(*)::text FROM asset_links"), "0")
        assertEquals(sql(settings, "SELECT count(*)::text FROM tombstones"), "0")
        val initial = snapshot(settings, generated = false)
        val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
        MediaOracleServer.served(database, clock = clock) { (client, port) =>
          var numbers = Map.empty[Long, Long]
          sequence.zipWithIndex.foreach { (capture, index) =>
            val before = snapshot(settings, generated = false)
            val path = if capture.request.method == "DELETE" then
              val number = capture.request.path.split('/').lastOption.getOrElse(fail("no deletion id")).toLong
              s"/api/asset-links/${numbers.getOrElse(number, number).toString}"
            else capture.request.path
            val response = basicRequest
              .method(Method(capture.request.method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
              .header("Content-Type", "application/json")
              .body(String(MediaOracle.checked(capture.request.body).toArray, UTF_8))
              .response(asByteArrayAlways)
              .send(client)
            val status = response.code.code
            if index == 6 then
              assertEquals(capture.response.status, 500)
              assertEquals(status, 400)
              assertEquals(snapshot(settings, generated = false), before)
            else
              assertEquals(status, capture.response.status, s"original link write ${index + 13}")
              val original = parsed(MediaOracle.checked(capture.response.body))
              val actual = parsed(response.body.toVector)
              if status >= 400 then
                assertEquals(errors(actual), errors(original))
                assertEquals(snapshot(settings, generated = false), before)
              else
                val projected = if capture.request.method == "POST" then
                  numbers = numbers.updated(id(original), id(actual))
                  identified(actual, id(original))
                else
                  val number = id(original)
                  assertEquals(id(actual), numbers.getOrElse(number, number))
                  identified(actual, number)
                assertNoDiff(encoded(OracleAnswer.sorted(projected)), encoded(OracleAnswer.sorted(original)))
            val stored = snapshot(settings, generated = true)
            assertEquals(
              stored,
              expected.lift(index + 1).getOrElse(fail("no original checkpoint")),
              s"original stored link write ${index + 13}"
            )
            Vector("assets", "media_links", "media_checks", "sources", "map_changes").foreach(table =>
              assertEquals(stored(table), initial(table), s"untouched link owner $table")
            )
          }
        }
      }
    }
