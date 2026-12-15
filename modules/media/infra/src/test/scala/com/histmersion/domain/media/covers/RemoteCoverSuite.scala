package com.histmersion
package domain.media.covers

import domain.kernel.problem.Problems
import domain.kernel.rights.Attribution
import domain.media.assets.{Asset, Bytes, Mime, NewFigure, ProviderAsset}
import domain.media.imports.{MediaHttp, MediaRequests}
import util.http.{Client, Header, Http, HttpProblem, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.storage.Content

import munit.{Assertions, FunSuite}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class RemoteCoverSuite extends FunSuite:
  private def key: CoverChoice.Key = CoverChoice.Key.Oclc(CoverChoice.Oclc("42"))
  private def settings: OpenLibrary.Settings = OpenLibrary.Settings(
    OpenLibrary.BaseUrl("https://covers.example.test"),
    OpenLibrary.BaseUrl("https://pages.example.test"),
    OpenLibrary.Size("L"),
    OpenLibrary.Size("M")
  )
  private def files(http: Http^): CoverFiles.Remote^ =
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit = Assertions.fail("unexpected retry")
    CoverFiles.Remote(
      settings,
      Bytes.Limit(1024L),
      MediaHttp(
        http,
        MediaRequests(
          MediaRequests.Interval(0L),
          Client.Seconds(30L),
          MediaRequests.Attempt(0),
          MediaRequests.Seconds(60L),
          MediaRequests.Redirects(5)
        ),
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        waiting
      )
    )

  private def picture(result: Either[Problems, OpenLibrary.Download]): ProviderAsset =
    result match
      case Right(OpenLibrary.Download.Picture(value)) => value
      case other                                      => fail(other.toString)

  test("Open Library retains original and thumbnail bytes, dimensions, credit and stable URL identity"):
    val requested = AtomicReference(Vector.empty[Url])
    val png = Vector[Byte](0x89.toByte, 'P', 'N', 'G') ++ Vector.fill[Byte](15)(0) ++ Vector[Byte](40, 0, 0, 0, 30)
    val http = Http.scripted { request =>
      val _ = requested.updateAndGet(_ :+ request.url)
      Right(
        Response(
          Status(200),
          Vector(Header(Header.Name("Content-Type"), Header.Value("image/png; fixture=yes"))),
          Content.from(png.iterator)
        )
      )
    }
    val value = picture(files(http).picture(key))
    assertEquals(value.figure.bytes, Bytes.from(png))
    assertEquals(value.figure.mime, Mime("image/png"))
    assertEquals(value.figure.width, Some(NewFigure.Width(40)))
    assertEquals(value.figure.height, Some(NewFigure.Height(30)))
    assertEquals(value.thumbnail, Some(value.figure))
    assertEquals(value.key, Asset.Key("oclc:42"))
    assertEquals(value.page, Asset.Url("https://pages.example.test/search?q=oclc%3A42"))
    assertEquals(value.original, Some(Asset.Url("https://covers.example.test/b/oclc/42-L.jpg")))
    assertEquals(value.rights.statement, None)
    assertEquals(value.rights.credit, Some(Attribution.Credit("Cover: Open Library")))
    assertEquals(
      requested.get(),
      Vector(
        Url("https://covers.example.test/b/oclc/42-L.jpg?default=false"),
        Url("https://covers.example.test/b/oclc/42-M.jpg?default=false")
      )
    )

  test("missing covers and nonimages are skipped while thumbnail refusals retain the original"):
    val missing = files(Http.scripted(_ => Right(Response(Status(404), Vector.empty, Content.utf8(""))))).picture(key)
    missing match
      case Right(OpenLibrary.Download.Skipped(reason)) => assertEquals(reason, OpenLibrary.Reason.Missing)
      case other                                       => fail(other.toString)
    val text = files(
      Http.scripted(_ =>
        Right(
          Response(
            Status(200),
            Vector(Header(Header.Name("Content-Type"), Header.Value("text/html"))),
            Content.utf8("not an image")
          )
        )
      )
    ).picture(key)
    text match
      case Right(OpenLibrary.Download.Skipped(reason)) =>
        assertEquals(reason, OpenLibrary.Reason.NotImage(Mime("text/html")))
      case other => fail(other.toString)
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted { request =>
      val asked = requests.updateAndGet(_ :+ request.url)
      Right(if asked.size == 1 then Response(Status(200), Vector.empty, Content.utf8("original"))
      else Response(Status(404), Vector.empty, Content.utf8("")))
    }
    val value = picture(files(http).picture(key))
    assertEquals(value.figure.mime, Mime("image/jpeg"))
    assertEquals(value.figure.bytes, Bytes.from("original".getBytes(UTF_8).toVector))
    assertEquals(value.thumbnail, None)

  test("upstream errors fail while bounded originals retain the oversized skip category without thumbnails"):
    val refused =
      files(Http.scripted(_ => Right(Response(Status(403), Vector.empty, Content.utf8("refused"))))).picture(key)
    assert(refused.isLeft)
    val requests = AtomicReference(Vector.empty[Url])
    val large = files(Http.scripted { request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(Status(200), Vector.empty, Content.from(Vector.fill[Byte](1025)(1).iterator)))
    }).picture(key)
    large match
      case Right(OpenLibrary.Download.Skipped(reason)) => assertEquals(reason, OpenLibrary.Reason.DownloadLimit)
      case other                                       => fail(other.toString)
    assertEquals(requests.get(), Vector(Url("https://covers.example.test/b/oclc/42-L.jpg?default=false")))

  test("a bounded thumbnail refusal keeps its original and a mixed failure is not mislabeled oversized"):
    val requests = AtomicReference(Vector.empty[Url])
    val value = picture(files(Http.scripted { request =>
      val asked = requests.updateAndGet(_ :+ request.url)
      Right(
        Response(
          Status(200),
          Vector.empty,
          if asked.size == 1 then Content.utf8("original") else Content.from(Vector.fill[Byte](1025)(1).iterator)
        )
      )
    }).picture(key))
    assertEquals(value.figure.bytes, Bytes.from("original".getBytes(UTF_8).toVector))
    assertEquals(value.thumbnail, None)
    assertEquals(requests.get().size, 2)
    val url = Url("https://covers.example.test/b/oclc/42-L.jpg?default=false")
    val problems = NonEmptyVector.of(HttpProblem.Oversized(url), HttpProblem.Malformed(url))
    assertEquals(files(Http.scripted(_ => Left(problems))).picture(key), Left(problems))

  test("blank MIME uses the JPEG fallback and an empty original is not mislabeled oversized"):
    val http = Http.scripted(_ =>
      Right(
        Response(
          Status(200),
          Vector(Header(Header.Name("Content-Type"), Header.Value(" ; charset=utf-8"))),
          Content.utf8("")
        )
      )
    )
    val value = picture(files(http).picture(key))
    assertEquals(value.figure.mime, Mime("image/jpeg"))
    assertEquals(value.figure.bytes, Bytes.from(Vector.empty))
    assertEquals(value.thumbnail, None)
