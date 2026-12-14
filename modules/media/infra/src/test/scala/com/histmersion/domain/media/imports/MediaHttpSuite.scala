package com.histmersion
package domain.media.imports

import util.http.{Address, Client, Header, Http, HttpProblem, Request, Response, Status, Url}
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.{Assertions, FunSuite}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class MediaHttpSuite extends FunSuite:
  private def settings: MediaRequests = MediaRequests(
    MediaRequests.Interval(0L),
    Client.Seconds(30L),
    MediaRequests.Attempt(5),
    MediaRequests.Seconds(60L),
    MediaRequests.Redirects(5)
  )
  private def now: Instant = Instant.parse("2026-12-14T12:00:00Z")
  private def response(status: Status, retry: Option[Header.Value]): Response =
    Response(status, retry.toVector.map(Header(Header.Name("Retry-After"), _)), Content.utf8(""))

  test("media retries preserve master's throttled statuses, exponential waits and exact retry budget"):
    Vector(Status(429), Status(502), Status(503), Status(504)).foreach { status =>
      assertEquals(
        MediaHttp.retry(response(status, None), MediaRequests.Attempt(0), settings, now),
        Some(Duration.ofSeconds(1L))
      )
      assertEquals(
        MediaHttp.retry(response(status, None), MediaRequests.Attempt(4), settings, now),
        Some(Duration.ofSeconds(16L))
      )
      assertEquals(MediaHttp.retry(response(status, None), MediaRequests.Attempt(5), settings, now), None)
    }
    Vector(Status(200), Status(403), Status(404), Status(500)).foreach { status =>
      assertEquals(MediaHttp.retry(response(status, None), MediaRequests.Attempt(0), settings, now), None)
    }

  test("Retry-After seconds and HTTP dates obey the cap while invalid values use exponential waits"):
    val cases = Vector(
      Header.Value("60") -> Some(Duration.ofSeconds(60L)),
      Header.Value("61") -> None,
      Header.Value("-1") -> Some(Duration.ZERO),
      Header.Value("invalid") -> Some(Duration.ofSeconds(2L)),
      Header.Value("Mon, 14 Dec 2026 12:00:30 GMT") -> Some(Duration.ofSeconds(30L)),
      Header.Value("Mon, 14 Dec 2026 11:59:30 GMT") -> Some(Duration.ZERO)
    )
    cases.foreach { (header, expected) =>
      assertEquals(
        MediaHttp.retry(response(Status(429), Some(header)), MediaRequests.Attempt(1), settings, now),
        expected
      )
    }

  test("requests pin each redirect and retry, retain timeout and byte caps, and never use unbounded sends"):
    val calls = AtomicReference(Vector.empty[(Request, Address, Response.Largest)])
    val resolutions = AtomicReference(Vector.empty[Url.Host])
    val waits = AtomicReference(Vector.empty[Duration])
    val original = Url("https://covers.example.test/image")
    val redirected = Url("https://images.example.test/image")
    val http = Http.scripted(
      _ => Assertions.fail("unbounded media send"),
      host =>
        val _ = resolutions.updateAndGet(_ :+ host)
        Right(Vector(Address.of(Vector[Byte](93, -72, -40, 34))))
      ,
      (request, address, largest) =>
        val asked = calls.updateAndGet(_ :+ ((request, address, largest)))
        Right(asked.size match
          case 1 =>
            Response(
              Status(302),
              Vector(Header(Header.Name("Location"), Header.Value("https://images.example.test/image"))),
              Content.utf8("")
            )
          case 2 =>
            Response(Status(429), Vector(Header(Header.Name("Retry-After"), Header.Value("2"))), Content.utf8(""))
          case _ => Response(Status(200), Vector.empty, Content.utf8("cover")))
    )
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit =
        val _ = waits.updateAndGet(_ :+ period)
    val client = MediaHttp(http, settings, Clock.fixed(now, ZoneOffset.UTC), waiting)
    assertEquals(
      client.get(original, Response.Largest(100L)).map(_.body.toBytes.toVector),
      Right("cover".getBytes(UTF_8).toVector)
    )
    assertEquals(calls.get().map(_._1.url), Vector(original, redirected, redirected))
    assertEquals(calls.get().map(_._1.timeout), Vector.fill(3)(Some(Client.Seconds(30L))))
    assertEquals(calls.get().map(_._3), Vector.fill(3)(Response.Largest(100L)))
    assertEquals(
      resolutions.get(),
      Vector(Url.Host("covers.example.test"), Url.Host("images.example.test"), Url.Host("images.example.test"))
    )
    assertEquals(waits.get(), Vector(Duration.ofSeconds(2L)))

  test("redirect loops stop at their budget and oversized responses fail at the HTTP boundary"):
    val calls = AtomicReference(Vector.empty[Url])
    val http = Http.scripted { request =>
      val _ = calls.updateAndGet(_ :+ request.url)
      Right(Response(Status(302), Vector(Header(Header.Name("Location"), Header.Value("/again"))), Content.utf8("")))
    }
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit = Assertions.fail("unexpected retry")
    val client = MediaHttp(
      http,
      settings.modify(_.redirects).setTo(MediaRequests.Redirects(2)),
      Clock.fixed(now, ZoneOffset.UTC),
      waiting
    )
    assertEquals(
      client.get(Url("https://covers.example.test/again"), Response.Largest(100L)).left.map(_.toVector),
      Left(Vector(MediaHttp.Problem.Redirected(Url("https://covers.example.test/again"))))
    )
    assertEquals(calls.get().size, 3)
    val large = Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8("too large"))))
    val bounded = MediaHttp(large, settings, Clock.fixed(now, ZoneOffset.UTC), waiting)
    assertEquals(
      bounded.get(Url("https://covers.example.test/large"), Response.Largest(2L)).left.map(_.toVector),
      Left(Vector(HttpProblem.Oversized(Url("https://covers.example.test/large"))))
    )
