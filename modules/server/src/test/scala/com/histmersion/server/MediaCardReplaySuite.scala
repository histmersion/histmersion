package com.histmersion
package server

import util.database.{Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.basicRequest
import sttp.model.Uri

import java.nio.charset.StandardCharsets.UTF_8

final class MediaCardReplaySuite extends FunSuite:
  private def parsed(body: String): Json = readFromString(body)(using JsonCodec.jsonValueCodec)
  private def field(value: Json, name: String): Json = value.asObject.flatMap(_(name)).getOrElse(fail(s"no $name"))

  MediaOracle.captures.zipWithIndex
    .filter { (capture, _) =>
      capture.request.method == "GET" && capture.request.path.matches("/api/(?:sources|places|events)/[^/]+")
    }
    .foreach { (capture, index) =>
      test(s"original card picture projection $index ${capture.request.path}") {
        val suite = s"media_card_$index"
        TestDatabase.scratch(suite) { settings =>
          TestDatabase.opened(settings, Instance.Holder("media-card-replay")) { database =>
            val _ = database.migrate().getOrElse(fail("migration failed"))
            MediaOracle.restore(suite, capture.checkpoint)
            val expected = parsed(String(MediaOracle.checked(capture.response.body).toArray, UTF_8))
            MediaOracleServer.served(database) { (client, port) =>
              val response =
                basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}")).send(client)
              assertEquals(response.code.code, capture.response.status)
              val name = if capture.request.path.startsWith("/api/sources/") then "illustration" else "media"
              assertEquals(field(parsed(response.body.merge), name), field(expected, name))
            }
          }
        }
      }
    }

  test("the restored source keeps original Markdown while full-page images resolve through its asset routes"):
    val capture =
      MediaOracle.captures
        .find(capture => capture.request.method == "GET" && capture.request.path == "/api/sources/zqfig2001_tell")
        .getOrElse(fail("no source checkpoint"))
    TestDatabase.scratch("media_source_page") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-source-page")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        MediaOracle.restore("media_source_page", capture.checkpoint)
        val expected = field(
          field(parsed(String(MediaOracle.checked(capture.response.body).toArray, UTF_8)), "source"),
          "ocrMarkdown"
        )
        MediaOracleServer.served(database) { (client, port) =>
          val source = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port${capture.request.path}")).send(client)
          assertEquals(source.code.code, 200)
          assertEquals(field(field(parsed(source.body.merge), "source"), "ocrMarkdown"), expected)
          val page =
            basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port/source/zqfig2001_tell?full=true")).send(client)
          assertEquals(page.code.code, 200)
          assert(page.body.merge.contains("/source/zqfig2001_tell/assets/fig-a.png"), page.body.merge)
          assert(page.body.merge.contains("/source/zqfig2001_tell/assets/fig-c.jpg"), page.body.merge)
        }
      }
    }
