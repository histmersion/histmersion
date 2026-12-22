package com.histmersion
package server

import api.media.assets.Asset as WireAsset
import api.media.pictures.Picture
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64

final class MediaWriteRoutesSuite extends FunSuite:
  import MediaReadRoutesSuite.{scenario, Answer, Server}

  private def json[A](answer: Answer)(using codec: KindlingsJsonValueCodec[A]): A =
    assertEquals(answer.status, 200, answer.text)
    readFromString[A](answer.text)(using codec)

  private def figures(server: Server): Vector[WireAsset.Info] =
    json[Vector[WireAsset.Info]](server.get("/api/sources/zqfig2001_tell/assets"))

  private def detail(server: Server, name: String): WireAsset =
    json[WireAsset](server.get(s"/api/sources/zqfig2001_tell/assets/$name/detail"))

  private def refused(answer: Answer, status: Int, text: String): Unit =
    assertEquals(answer.status, status, answer.text)
    assert(answer.text.contains(text), answer.text)

  test("an upload refuses unreadable and empty figures by name and stores nothing"):
    scenario { server =>
      val before = figures(server)
      refused(
        server.send(
          method = "POST",
          path = "/api/sources/zqfig2001_tell/assets",
          contentType = "application/json",
          body = """[{"name":"bad.png","mime":"image/png","base64":"%%%"}]""".getBytes(UTF_8)
        ),
        400,
        "asset 'bad.png': not valid base64"
      )
      refused(
        server.send(
          method = "POST",
          path = "/api/sources/zqfig2001_tell/assets",
          contentType = "application/json",
          body = """[{"name":"none.png","mime":"image/png","base64":""}]""".getBytes(UTF_8)
        ),
        400,
        "asset 'none.png': empty"
      )
      assertEquals(figures(server), before)
    }

  test("licence fill previews without writing, refuses an unreadable mode and needs media write permission"):
    scenario { server =>
      val before = server.get("/api/media?limit=100").text
      val preview = server.written(method = "POST", path = "/api/media/fill-licences", body = "")
      assert(preview.text.contains(""""applied":false"""), preview.text)
      assertEquals(server.get("/api/media?limit=100").text, before)
      val unreadable = server.send(
        method = "POST",
        path = "/api/media/fill-licences?apply=invalid",
        contentType = "application/json",
        body = Array.emptyByteArray
      )
      assertEquals(unreadable.status, 400, unreadable.text)
      assertEquals(server.get("/api/media?limit=100").text, before)
    }
    MediaReadRoutesSuite.empty(TestComposition.reader) { server =>
      Vector("/api/media/fill-licences", "/api/media/fill-licences?apply=true").foreach { path =>
        val answer =
          server.send(method = "POST", path = path, contentType = "application/json", body = Array.emptyByteArray)
        assertEquals(answer.status, 403, path)
      }
    }

  test("an uploaded cover is a Calibre picture targeting its source as cover; refused uploads change nothing"):
    scenario { server =>
      val cover = json[Picture.Page](server.get("/api/media?provider=calibre")).items match
        case Vector(only) => only
        case other        => fail(s"expected one cover, found ${other.size}")
      assertEquals(
        (cover.name.shown, cover.providerKey.map(_.shown), cover.sourceUrl.map(_.shown), cover.kind.map(_.toString)),
        ("cover-calibre-5.jpeg", Some("5"), Some("calibre:book/5"), Some("Photo"))
      )
      assertEquals(cover.credit.map(_.shown), Some("Cover: the local Calibre library"))
      assertEquals(
        cover.targets.map(target => (target.targetId.shown, target.role.toString, target.property.map(_.shown))),
        Vector(("zqbook1999_ships", "Cover", Some("calibre")))
      )
      val before = server.get("/api/media?limit=100").text
      val jpeg = server.get(cover.fileUrl.shown).bytes.toArray
      Vector(
        ("/api/media/sources/zqbook1999_ships/cover?key=5&provider=open-library", jpeg, 400, "calibre only"),
        (
          "/api/media/sources/zqbook1999_ships/cover?key=5",
          "text".getBytes(UTF_8),
          400,
          "not a JPEG, PNG, GIF or WebP"
        ),
        ("/api/media/sources/zqnone1900_x/cover?key=5", jpeg, 404, "No source 'zqnone1900_x'"),
        ("/api/media/sources/zqbook1999_ships/cover?key=5", Array.emptyByteArray, 400, "the cover is empty")
      ).foreach { (path, body, status, text) =>
        refused(
          server.send(method = "PUT", path = path, contentType = "application/octet-stream", body = body),
          status,
          text
        )
        assertEquals(server.get("/api/media?limit=100").text, before, path)
      }
    }

  test("a cover run previews without writing and refuses a run over every source outside a job"):
    scenario { server =>
      val before = server.get("/api/media?limit=100").text
      val card = server.get("/api/sources/zqfig2001_tell").text
      val preview = server.written(
        method = "POST",
        path = "/api/media/covers",
        body = """{"dryRun":true,"covers":true,"illustrations":true}"""
      )
      assert(preview.text.contains(""""dryRun":true"""), preview.text)
      assertEquals(server.get("/api/media?limit=100").text, before)
      assertEquals(server.get("/api/sources/zqfig2001_tell").text, card)
      refused(
        server.send(
          method = "POST",
          path = "/api/media/covers",
          contentType = "application/json",
          body = """{"dryRun":false}""".getBytes(UTF_8)
        ),
        400,
        "a run over every source is a job"
      )
      assertEquals(server.get("/api/media?limit=100").text, before)
    }
    MediaReadRoutesSuite.empty(TestComposition.reader) { server =>
      val covers = server.send(
        method = "POST",
        path = "/api/media/covers",
        contentType = "application/json",
        body = """{"dryRun":true}""".getBytes(UTF_8)
      )
      assertEquals(covers.status, 403, covers.text)
      val upload = server.send(
        method = "PUT",
        path = "/api/media/sources/zqbook1999_ships/cover?key=5",
        contentType = "application/octet-stream",
        body = "x".getBytes(UTF_8)
      )
      assertEquals(upload.status, 403, upload.text)
    }

  test("an additive upload under a stored name keeps the stored bytes, and the upload is idempotent"):
    scenario { server =>
      val before = figures(server)
      val other = server.get("/source/zqfig2001_tell/assets/fig-c.jpg").bytes.toArray
      val upload =
        s"""[{"name":"fig-a.png","mime":"image/png","base64":"${Base64.getEncoder.encodeToString(other)}"}]"""
      val _ = server.written(method = "POST", path = "/api/sources/zqfig2001_tell/assets", body = upload)
      val once = figures(server)
      assertEquals(once.find(_.name.shown == "fig-a.png"), before.find(_.name.shown == "fig-a.png"))
      assertEquals(once.map(_.name), before.map(_.name))
      val _ = server.written(method = "POST", path = "/api/sources/zqfig2001_tell/assets", body = upload)
      assertEquals(figures(server), once)
    }

  test(
    "a patch keeps a figure's identity and bytes; an inverted period, a stale revision and a missing figure change nothing"
  ):
    scenario { server =>
      val cove = detail(server, "fig-c.jpg")
      val path = "/api/sources/zqfig2001_tell/assets/fig-c.jpg"
      refused(
        server.send(
          method = "PATCH",
          path = path,
          contentType = "application/json",
          body = s"""{"revision":${cove.revision.shown},"periodEnd":-1500}""".getBytes(UTF_8)
        ),
        400,
        "problems"
      )
      assertEquals(detail(server, "fig-c.jpg"), cove)
      val captioned = server.written(
        method = "PATCH",
        path = path,
        body = s"""{"revision":${cove.revision.shown},"caption":"The cove at dawn"}"""
      )
      val after = readFromString[WireAsset](captioned.text)
      assertEquals(
        (after.uid, after.name, after.mime, after.bytes, after.sha256, after.periodStart, after.periodEnd),
        (cove.uid, cove.name, cove.mime, cove.bytes, cove.sha256, cove.periodStart, cove.periodEnd)
      )
      assertEquals(after.caption.map(_.shown), Some("The cove at dawn"))
      assertNotEquals(after.revision, cove.revision)
      val stale = server.send(
        method = "PATCH",
        path = path,
        contentType = "application/json",
        body = s"""{"revision":${cove.revision.shown},"caption":"stale"}""".getBytes(UTF_8)
      )
      assert(stale.status >= 400, stale.text)
      assertEquals(detail(server, "fig-c.jpg"), after)
      refused(
        server.send(
          method = "PATCH",
          path = "/api/sources/zqfig2001_tell/assets/nope.png",
          contentType = "application/json",
          body = """{"revision":1,"caption":"x"}""".getBytes(UTF_8)
        ),
        404,
        "No asset 'zqfig2001_tell/nope.png'"
      )
    }
