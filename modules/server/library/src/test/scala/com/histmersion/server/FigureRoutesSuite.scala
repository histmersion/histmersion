package com.histmersion
package server

import api.kernel.creator.Creation
import api.media.assets.Asset
import domain.media.assets.Bytes
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class FigureRoutesSuite extends FunSuite:
  import FigureRoutesSuite.*

  private def served[A](role: Roles.Name = TestLibraryDefaults.owner)(
      work: ((Method, String, String) => Reply) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector(loopback), role).composition
    val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path, body) =>
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .body(body)
            .response(asByteArrayAlways)
            .send(client)
          Reply(
            response.code.code,
            String(response.body, "UTF-8"),
            response.body.toVector,
            cache = response.header("Cache-Control"),
            mime = response.contentType
          )
        )
      finally client.close()
    }

  private val source = "/api/sources/figure2026_source"
  private val detail = s"$source/assets/a.png/detail"
  private val upload = """[{"name":"a.png","mime":"application/custom","base64":"AQID","width":7,"sha256":"ignored"}]"""

  test("figure upload preserves MIME and bytes, ignores a supplied hash and exposes creation metadata"):
    served() { send =>
      assertEquals(send(Method.PUT, source, """{"title":"Figures"}""").status, 200)
      val stored = send(Method.POST, s"$source/assets", upload)
      assertEquals(stored.status, 200, stored.text)
      assertEquals(
        readFromString[Asset.Stored](stored.text),
        Asset.Stored(Asset.Source("figure2026_source"), Asset.Count(1))
      )
      val response = send(Method.GET, detail, "")
      assertEquals(response.status, 200, response.text)
      val found = readFromString[Asset](response.text)
      assertEquals(found.sha256, Asset.Sha256.lift.carried(Bytes.sha256(Bytes.from(Vector[Byte](1, 2, 3)))))
      assertEquals(found.mime, Asset.Mime("application/octet-stream"))
      assertEquals(found.width, Some(Asset.Width(7)))
      assertEquals(found.height, None)
      assertEquals(found.creator.kind, Creation.Kind.Unattributed)
      assert(found.createdAt.isDefined)
      val binary = send(Method.GET, "/source/figure2026_source/assets/a.png", "")
      assertEquals(binary.status, 200, binary.text)
      assertEquals(binary.bytes, Vector[Byte](1, 2, 3))
      assertEquals(binary.mime, Some("application/octet-stream"))
      assertEquals(binary.cache, Some("public, max-age=31536000, immutable"))
      val listing = send(Method.GET, s"$source/assets", "")
      assertEquals(listing.status, 200, listing.text)
      assert(listing.text.contains("\"name\":\"a.png\""), listing.text)
      val missing = send(Method.GET, "/api/sources/missing2026_source/assets", "")
      assertEquals(missing.status, 200, missing.text)
      assertEquals(missing.text, "[]")
      val noFile = send(Method.GET, "/source/figure2026_source/assets/missing.png", "")
      assertEquals(noFile.status, 404, noFile.text)
      assert(noFile.text.contains("No asset 'missing.png' for 'figure2026_source'"), noFile.text)
      assertEquals(
        readFromString[Asset.Stored](send(Method.POST, s"$source/assets", upload).text).stored,
        Asset.Count(1)
      )
      val refused = send(
        Method.POST,
        s"$source/assets",
        """[{"name":"b.png","mime":"image/png","base64":"AQIE"},{"name":"bad.png","mime":"image/png","base64":"%%%"}]"""
      )
      assertEquals(refused.status, 400, refused.text)
      assert(refused.text.contains("asset 'bad.png': not valid base64 (Illegal base64 character 25)"), refused.text)
      assertEquals(send(Method.GET, s"$source/assets/b.png/detail", "").status, 404)
      assertEquals(readFromString[Asset](send(Method.GET, detail, "").text), found)
    }

  test("revisioned metadata patches distinguish omission and null, and refusals leave the row unchanged"):
    served() { send =>
      assertEquals(send(Method.PUT, source, """{"title":"Figures"}""").status, 200)
      assertEquals(send(Method.POST, s"$source/assets", upload).status, 200)
      val initial = readFromString[Asset](send(Method.GET, detail, "").text)
      val filled = send(
        Method.PATCH,
        s"$source/assets/a.png",
        s"""{"revision":${initial.revision.shown},"kind":"photo","caption":"A figure","license":"CC0","lat":1,"lon":2,"periodStart":-100,"periodEnd":100}"""
      )
      assertEquals(filled.status, 200, filled.text)
      val before = readFromString[Asset](filled.text)
      val inverted = send(
        Method.PATCH,
        s"$source/assets/a.png",
        s"""{"revision":${before.revision.shown},"caption":"must roll back","periodStart":200}"""
      )
      assertEquals(inverted.status, 400, inverted.text)
      assertEquals(readFromString[Asset](send(Method.GET, detail, "").text), before)
      val stale =
        send(Method.PATCH, s"$source/assets/a.png", s"""{"revision":${initial.revision.shown},"caption":null}""")
      assertEquals(stale.status, 409, stale.text)
      val omitted = send(Method.PATCH, s"$source/assets/a.png", s"""{"revision":${before.revision.shown}}""")
      assertEquals(omitted.status, 200, omitted.text)
      val retained = readFromString[Asset](omitted.text)
      assertEquals(retained.caption, before.caption)
      assertEquals(retained.periodStart, before.periodStart)
      val cleared = send(
        Method.PATCH,
        s"$source/assets/a.png",
        s"""{"revision":${retained.revision.shown},"kind":null,"caption":null,"license":null,"lat":null,"periodStart":null,"periodEnd":null}"""
      )
      assertEquals(cleared.status, 200, cleared.text)
      val after = readFromString[Asset](cleared.text)
      assertEquals(
        (after.kind, after.caption, after.license, after.lat, after.lon, after.periodStart, after.periodEnd),
        (None, None, None, None, None, None, None)
      )
      assertEquals(after.uid, initial.uid)
      assertEquals(after.sha256, initial.sha256)
      assertEquals(after.creator, initial.creator)
    }

  test("source admission precedes decoding and strict writes reject unknown keys"):
    served() { send =>
      val absent = send(
        Method.POST,
        "/api/sources/missing2026_source/assets",
        """[{"name":"bad.png","mime":"image/png","base64":"%%%"}]"""
      )
      assertEquals(absent.status, 404, absent.text)
      assertEquals(send(Method.POST, "/api/sources/bad%20key/assets", upload).status, 400)
      assertEquals(send(Method.PUT, source, """{"title":"Figures"}""").status, 200)
      val unknown =
        send(Method.POST, s"$source/assets", """[{"name":"a.png","mime":"image/png","base64":"AQID","typo":1}]""")
      assertEquals(unknown.status, 400, unknown.text)
      assert(unknown.text.contains("typo"), unknown.text)
      assertEquals(send(Method.GET, detail, "").status, 404)
    }

  test("source figure reads and writes require their independent media grants"):
    served(TestLibraryDefaults.researcher) { send =>
      Vector(
        send(Method.GET, s"$source/assets", ""),
        send(Method.GET, detail, ""),
        send(Method.GET, "/source/figure2026_source/assets/a.png", ""),
        send(Method.POST, s"$source/assets", upload),
        send(Method.PATCH, s"$source/assets/a.png", """{"revision":1}""")
      ).foreach(reply => assertEquals(reply.status, 403, reply.text))
    }

object FigureRoutesSuite:
  final case class Reply(status: Int, text: String, bytes: Vector[Byte], cache: Option[String], mime: Option[String])
