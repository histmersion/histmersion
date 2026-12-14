package com.histmersion
package kernel.boundary.converter

import domain.kernel.entity.{Id, IdSource}
import util.http.{Client, Http, Method, Request, Response, Status, Url}
import util.storage.Content

import munit.FunSuite

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

final class ConverterHttpSuite extends FunSuite:
  private def ids: IdSource = new IdSource:
    def next[E](): Id[E] = Id.v7[E](Instant.EPOCH, Id.Random(high = 1L, low = 2L))

  private def settings: Conversion.Settings = Conversion.Settings(
    Url("http://converter.test/"),
    Client.Seconds(600L),
    Conversion.Seconds(2L),
    Conversion.Seconds(8L),
    Conversion.Seconds(15L),
    Conversion.Dpi(150),
    Conversion.Pixels(2000)
  )
  private def upload: Conversion.Upload =
    Conversion.Upload(Conversion.Filename("../../a\"\r\n.pdf"), Content.utf8("%PDF-fixture"), Conversion.Quality.Fast)
  private def response(status: Status, body: String): Response = Response(status, Vector.empty, Content.utf8(body))

  test("page budgets match master for text, scanned, quality, capped scans and an older sidecar"):
    val client = ConverterHttp(Http.scripted(_ => Right(response(Status(200), "ok"))), settings, ids)
    def pages(total: Conversion.Pages, scanned: Conversion.Pages): Option[Conversion.Inspection] =
      Some(Conversion.Inspection(pages = total, scanned = scanned))
    assertEquals(client.budget(None, Conversion.Quality.High), Client.Seconds(600L))
    assertEquals(
      client.budget(pages(total = Conversion.Pages(10), scanned = Conversion.Pages(0)), Conversion.Quality.Fast),
      Client.Seconds(600L)
    )
    assertEquals(
      client.budget(pages(total = Conversion.Pages(600), scanned = Conversion.Pages(0)), Conversion.Quality.Fast),
      Client.Seconds(1200L)
    )
    assertEquals(
      client.budget(pages(total = Conversion.Pages(600), scanned = Conversion.Pages(0)), Conversion.Quality.High),
      Client.Seconds(4800L)
    )
    assertEquals(
      client.budget(pages(total = Conversion.Pages(155), scanned = Conversion.Pages(155)), Conversion.Quality.Fast),
      Client.Seconds(2325L)
    )
    assertEquals(
      client.budget(pages(total = Conversion.Pages(400), scanned = Conversion.Pages(100)), Conversion.Quality.Fast),
      Client.Seconds(2100L)
    )
    assertEquals(
      client.budget(pages(total = Conversion.Pages(10), scanned = Conversion.Pages(99)), Conversion.Quality.Fast),
      Client.Seconds(600L)
    )

  test("inspection sets the conversion request's budget and multipart carries the original and options"):
    val seen = AtomicReference(Vector.empty[Request])
    val http = Http.scripted { request =>
      val _ = seen.updateAndGet(_ :+ request)
      Right(if request.url == Url("http://converter.test/inspect") then
        response(Status(200), """{"pages":155,"scanned":155}""")
      else
        response(
          Status(200),
          """{"markdown":"# OCR","pages":155,"images":[{"name":"a.png","mime":"image/png","base64":"AA==","width":1,"height":2,"sha256":"abc"}],"filename":"a.pdf"}"""
        ))
    }
    val result = ConverterHttp(http, settings, ids).convert(upload).getOrElse(fail("no conversion"))
    assertEquals(result.markdown, Conversion.Markdown("# OCR"))
    assertEquals(result.pages, Conversion.Pages(155))
    assertEquals(result.images.map(_.width), Vector(Some(Conversion.Image.Dimension(1))))
    assertEquals(seen.get().map(_.timeout), Vector(Some(Client.Seconds(60L)), Some(Client.Seconds(2325L))))
    assert(seen.get().forall(_.method == Method.Post))
    assert(seen.get().forall(_.protocol == Client.Protocol.Http1))
    val multipart = seen.get().last.body.getOrElse(fail("no multipart")).text
    assert(multipart.contains("%PDF-fixture"))
    assert(multipart.contains("filename=\"a---.pdf\""), multipart)
    assert(multipart.contains("name=\"force_quality\"\r\n\r\nfalse"))
    assert(multipart.contains("name=\"dpi\"\r\n\r\n150"))
    assert(multipart.contains("name=\"max_image_px\"\r\n\r\n2000"))

  test("missing inspection uses the minimum; refusals retain status and bounded details; malformed JSON fails"):
    val status = AtomicReference(Status(422))
    val http = Http.scripted { request =>
      Right(if request.url == Url("http://converter.test/inspect") then response(Status(404), "old sidecar")
      else
        assertEquals(request.timeout, Some(Client.Seconds(600L)))
        response(status.get(), "x" * 500))
    }
    val client = ConverterHttp(http, settings, ids)
    val refusal = client.convert(upload).left.toOption.getOrElse(fail("not refused")).head
    refusal match
      case Conversion.Problem.Refused(url, code, detail) =>
        assertEquals(url, settings.url)
        assertEquals(code, Status(422))
        assertEquals(detail.toString.length, 400)
      case _ => fail(refusal.toString)
    status.set(Status(200))
    assert(
      client
        .convert(upload)
        .left
        .toOption
        .exists(_.head match {
          case Conversion.Problem.Unreadable(_, _) => true
          case _                                   => false
        })
    )

  test("the health request is bounded independently"):
    val http = Http.scripted { request =>
      assertEquals(request.url, Url("http://converter.test/health"))
      assertEquals(request.timeout, Some(Client.Seconds(5L)))
      Right(response(Status(200), "{\"status\":\"ok\"}"))
    }
    assertEquals(ConverterHttp(http, settings, ids).health, Right(()))

  test("thumbnails send the original and configured size without inspecting a document"):
    val http = Http.scripted { request =>
      assertEquals(request.url, Url("http://converter.test/thumbnail"))
      assertEquals(request.timeout, Some(Client.Seconds(60L)))
      assertEquals(request.protocol, Client.Protocol.Http1)
      val body = request.body.getOrElse(fail("no upload")).text
      assert(body.contains("%PDF-fixture"))
      assert(body.contains("name=\"max_px\"\r\n\r\n330"), body)
      assert(!body.contains("force_quality"), body)
      Right(response(Status(200), """{"mime":"image/png","base64":"AA==","width":12,"height":7}"""))
    }
    assertEquals(
      ConverterHttp(http, settings, ids).thumbnail(upload, Conversion.Pixels(330), Client.Seconds(60L)),
      Right(
        Conversion.Thumbnail(
          Conversion.Image.Mime("image/png"),
          Conversion.Image.Base64("AA=="),
          width = Conversion.Image.Dimension(12),
          height = Conversion.Image.Dimension(7)
        )
      )
    )

  test("thumbnail refusals and malformed responses remain typed converter problems"):
    Vector(Status(422), Status(200)).foreach { status =>
      val client = ConverterHttp(Http.scripted(_ => Right(response(status, "broken"))), settings, ids)
      assert(client.thumbnail(upload, Conversion.Pixels(330), Client.Seconds(60L)).isLeft)
    }
