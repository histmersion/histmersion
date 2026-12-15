package com.histmersion
package domain.media.imports

import domain.kernel.problem.Problems
import util.http.{Client, Header, HttpProblem, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.plugins.guard.GrantedHttp
import util.runtime.{Live, RateGate}
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.collection.mutable.ArrayBuffer

final class ImportTransportSuite extends FunSuite:
  private def clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
  private def settings = MediaRequests(
    MediaRequests.Interval(0L),
    Client.Seconds(37L),
    MediaRequests.Attempt(2),
    MediaRequests.Seconds(10L),
    MediaRequests.Redirects(5)
  )
  private def response(status: Status, headers: Vector[Header] = Vector.empty) =
    Response(status, headers, Content.utf8("fixture"))

  private def transport(waiting: MediaHttp.Wait): ImportTransport =
    val gate = RateGate(clock, Duration.ZERO)
    val pacing = new ImportTransport.Pacing:
      def enter(settings: MediaRequests): Unit = gate.enter()
    ImportTransport(Live.fixed(settings), pacing, clock, waiting)

  test("retryable statuses share the import budget and timeout"):
    Vector(Status(429), Status(502), Status(503), Status(504)).foreach { status =>
      val requests = ArrayBuffer.empty[Option[Client.Seconds]]
      val waits = ArrayBuffer.empty[Duration]
      val called = new GrantedHttp.Getter:
        def get(timeout: Option[Client.Seconds]): Either[Problems, Response] =
          requests += timeout
          Right(response(if requests.size < 3 then status else Status(200)))
      val waiting = new MediaHttp.Wait:
        def pause(period: Duration): Unit =
          waits += period
          ()
      val result = transport(waiting).get(called)
      assertEquals(result.map(_.status), Right(Status(200)))
      assertEquals(waits.toVector, Vector(Duration.ofSeconds(1L), Duration.ofSeconds(2L)))
      assertEquals(requests.toVector, Vector.fill(3)(Some(settings.timeout)))
    }

  test("a Retry-After beyond the cap retains the final status without retrying"):
    val requests = ArrayBuffer.empty[Option[Client.Seconds]]
    val answer = response(Status(429), Vector(Header(Header.Name("Retry-After"), Header.Value("11"))))
    val called = new GrantedHttp.Getter:
      def get(timeout: Option[Client.Seconds]): Either[Problems, Response] =
        requests += timeout
        Right(answer)
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit = fail("an over-budget retry waited")
    assertEquals(
      transport(waiting).get(called).map(_.status),
      Right(Status(429))
    )
    assertEquals(requests.size, 1)

  test("transport failures are retained without replaying a request"):
    val requests = ArrayBuffer.empty[Option[Client.Seconds]]
    val called = new GrantedHttp.Getter:
      def get(timeout: Option[Client.Seconds]): Either[Problems, Response] =
        requests += timeout
        Left(NonEmptyVector.one(HttpProblem.TimedOut(Url("https://api.example.test/item"), settings.timeout)))
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit = fail("a transport failure waited")
    assert(transport(waiting).get(called).isLeft)
    assertEquals(requests.size, 1)

  test("the host interval and collection interval both constrain pacing"):
    val floor = settings.modify(_.interval).setTo(MediaRequests.Interval(500L))
    assertEquals(ImportTransport.gap(floor, Duration.ofMillis(100L)), Duration.ofMillis(500L))
    assertEquals(ImportTransport.gap(floor, Duration.ofMillis(1000L)), Duration.ofMillis(1000L))

  test("retained transports read fresh settings for each logical request"):
    val configuration = AtomicReference(settings)
    val policy = new Live[MediaRequests]:
      def current: MediaRequests = configuration.get()
    val intervals = ArrayBuffer.empty[MediaRequests.Interval]
    val pacing = new ImportTransport.Pacing:
      def enter(current: MediaRequests): Unit =
        intervals += current.interval
        ()
    val requests = ArrayBuffer.empty[Option[Client.Seconds]]
    val called = new GrantedHttp.Getter:
      def get(timeout: Option[Client.Seconds]): Either[Problems, Response] =
        requests += timeout
        Right(response(Status(200)))
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit = fail("a successful request retried")
    val client = ImportTransport(policy, pacing, clock, waiting)
    assert(client.get(called).isRight)
    configuration.set(
      settings.modify(_.timeout).setTo(Client.Seconds(53L)).modify(_.interval).setTo(MediaRequests.Interval(250L))
    )
    assert(client.get(called).isRight)
    assertEquals(requests.toVector, Vector(Some(Client.Seconds(37L)), Some(Client.Seconds(53L))))
    assertEquals(intervals.toVector, Vector(MediaRequests.Interval(0L), MediaRequests.Interval(250L)))
