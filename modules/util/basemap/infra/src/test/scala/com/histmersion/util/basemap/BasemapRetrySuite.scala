package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Client, Header, Http, HttpProblem, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicLong, AtomicReference}
import munit.FunSuite

final class BasemapRetrySuite extends FunSuite:
  private val source = BasemapServiceContract.site.sources.head
  private val archive: Vector[Byte] = BasemapServiceContract.archive
  private val header: PmTiles.Header = PmTiles.parseHeader(archive.take(127)).toOption.getOrElse(fail("archive header"))

  private def isData(request: Request): Boolean = request.headers
    .find(_.name == Header.Name("Range"))
    .map(header => Basemap.Text.rawOf(Basemap.Text.lift.carried(header.value)))
    .flatMap(_.stripPrefix("bytes=").takeWhile(_ != '-').toLongOption)
    .exists(_ >= PmTiles.ByteOffset.rawOf(header.dataOffset))

  final private class Waiting extends HttpBasemapFetch.Wait:
    private val waits: AtomicReference[Vector[Long]] = AtomicReference(Vector.empty)
    def slept(expected: Vector[Duration]): Boolean = waits.get() == expected.map(_.toMillis)
    def sleep(duration: Duration): Unit =
      val _ = waits.updateAndGet(_ :+ duration.toMillis)

  private def provider(
      http: Http,
      waiting: Waiting = new Waiting,
      retries: BasemapRetry.Retries = BasemapRetry.Retries(3),
      gap: HttpBasemapFetch.Gap = HttpBasemapFetch.Gap(0L),
      clock: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
  ): HttpBasemapFetch = HttpBasemapFetch(
    http,
    BasemapServiceContract.grants,
    Response.Largest(1024L),
    clock,
    PmTiles.ByteCount(1024L),
    retries = retries,
    gap = gap,
    pause = waiting
  )

  test("a temporary provider slowdown is retried before archive planning continues"):
    val calls = AtomicInteger(0)
    val waiting = new Waiting
    val http = Http.scripted { request =>
      if calls.getAndIncrement() == 0 then
        Right(
          Response(Status(503), Vector(Header(Header.Name("Retry-After"), Header.Value("0"))), Content.utf8("busy"))
        )
      else Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val store = StorageBasemapStore.inMemory
    val result = provider(http, waiting).transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assert(result.isRight)
    assert(store.read(source.layer).toOption.flatten.isDefined)
    assert(waiting.slept(Vector(Duration.ZERO)))

  test("a dropped connection is retried before archive planning continues"):
    val calls = AtomicInteger(0)
    val waiting = new Waiting
    val http = Http.scripted { request =>
      if calls.getAndIncrement() == 0 then
        Left(NonEmptyVector.one(HttpProblem.TimedOut(request.url, Client.Seconds(1L))))
      else Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val result =
      provider(http, waiting).transfer(
        source,
        StorageBasemapStore.inMemory,
        Basemap.DryRun.Apply,
        Basemap.Cancellation.never
      )
    assert(result.isRight)
    assert(waiting.slept(Vector(Duration.ofSeconds(1L))))

  test("the extraction gap follows completion of the previous response"):
    val ticks = AtomicLong(1000L)
    val clock = new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock =
        val _ = zone
        this
      def instant(): Instant = Instant.ofEpochMilli(ticks.get())
      override def millis(): Long = ticks.getAndIncrement()
    val completed = AtomicLong(0L)
    val gaps = AtomicReference(Vector.empty[Long])
    val http = Http.scripted { request =>
      val previous = completed.get()
      if previous != 0L then
        val _ = gaps.updateAndGet(_ :+ (clock.millis() - previous))
      val _ = ticks.addAndGet(20L)
      completed.set(clock.millis())
      Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val fetch = provider(http, gap = HttpBasemapFetch.Gap(10L), clock = clock)
    assert(
      fetch.transfer(source, StorageBasemapStore.inMemory, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight
    )
    assert(gaps.get().nonEmpty)
    assert(gaps.get().forall(_ >= 10L), gaps.get().toString)

  test("an exhausted request preserves the previous archive and uses only its configured retries"):
    val calls = AtomicInteger(0)
    val waiting = new Waiting
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(source.layer, archive), Right(()))
    val http = Http.scripted { _ =>
      val _ = calls.incrementAndGet()
      Right(Response(Status(503), Vector.empty, Content.utf8("busy")))
    }
    assert(provider(http, waiting).transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
    assertEquals(calls.get(), 4)
    assert(waiting.slept(Vector(Duration.ofSeconds(1L), Duration.ofSeconds(2L), Duration.ofSeconds(4L))))
    assertEquals(store.read(source.layer), Right(Some(archive)))

  test("zero retries and an excessive Retry-After both stop after the first response"):
    Vector((BasemapRetry.Retries(0), "0"), (BasemapRetry.Retries(3), "301")).foreach { (retries, after) =>
      val calls = AtomicInteger(0)
      val waiting = new Waiting
      val http = Http.scripted { _ =>
        val _ = calls.incrementAndGet()
        Right(
          Response(
            Status(503),
            Vector(Header(Header.Name("Retry-After"), Header.Value.lift.carried(Basemap.Text.lifted(after)))),
            Content.utf8("busy")
          )
        )
      }
      assert(
        provider(http, waiting, retries)
          .transfer(source, StorageBasemapStore.inMemory, Basemap.DryRun.Apply, Basemap.Cancellation.never)
          .isLeft
      )
      assertEquals(calls.get(), 1)
      assert(waiting.slept(Vector.empty))
    }

  test("malformed and oversized requests are never retried"):
    Vector(HttpProblem.Malformed(source.url), HttpProblem.Oversized(source.url)).foreach { problem =>
      val calls = AtomicInteger(0)
      val waiting = new Waiting
      val http = Http.scripted { _ =>
        val _ = calls.incrementAndGet()
        Left(NonEmptyVector.one(problem))
      }
      val result = provider(http, waiting).transfer(
        source,
        StorageBasemapStore.inMemory,
        Basemap.DryRun.Apply,
        Basemap.Cancellation.never
      )
      assertEquals(result.left.toOption.map(_.head), Some(problem))
      assertEquals(calls.get(), 1)
      assert(waiting.slept(Vector.empty))
    }

  test("a slowdown before a streamed body retries the same pinned range"):
    val data = AtomicReference(Vector.empty[Request])
    val waiting = new Waiting
    val http = Http.scripted { request =>
      val seen = if isData(request) then data.getAndUpdate(_ :+ request).size else -1
      if seen == 0 then
        Right(
          Response(Status(503), Vector(Header(Header.Name("Retry-After"), Header.Value("0"))), Content.utf8("busy"))
        )
      else Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val result = provider(http, waiting).transfer(
      source,
      StorageBasemapStore.inMemory,
      Basemap.DryRun.Apply,
      Basemap.Cancellation.never
    )
    assert(result.isRight)
    assertEquals(data.get().size, 2)
    assertEquals(data.get().map(_.headers).distinct.size, 1)
    assert(data.get().forall(_.headers.exists(_.name == Header.Name("If-Match"))))
    assert(waiting.slept(Vector(Duration.ZERO)))

  test("a truncated streamed body stops without replay and is downloaded whole on resume"):
    val calls = AtomicInteger(0)
    val waiting = new Waiting
    val http = Http.scripted { request =>
      val response = BasemapServiceContract.rangeResponse(request, archive)
      if isData(request) && calls.getAndIncrement() == 0 then
        Right(response.modify(_.body).setTo(Content.ofVector(response.body.toBytes.toVector.take(3))))
      else Right(response)
    }
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(source.layer, archive), Right(()))
    val fetch = provider(http, waiting)
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
    assertEquals(calls.get(), 1)
    assertEquals(store.read(source.layer), Right(Some(archive)))
    assert(waiting.slept(Vector.empty))
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    assertEquals(calls.get(), 2)

  final private class FailedBody(store: BasemapStore^, failures: AtomicInteger) extends BasemapStore:
    export store.{at as _, writeStreaming as _, *}
    def at(key: Key): BasemapStore^ = new FailedBody(store.at(key), failures)
    def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit] =
      val failing = new BasemapStore.Producer:
        def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] =
          val observing = new BasemapStore.Writer:
            def append(bytes: Vector[Byte]): Either[Problems, Unit] = writer.append(bytes).flatMap { _ =>
              if failures.getAndIncrement() == 0 then
                Left(NonEmptyVector.one(HttpProblem.TimedOut(source.url, Client.Seconds(1L))))
              else Right(())
            }
          producer.produce(observing)
      store.writeStreaming(layer, failing)

  test("a redirected stream cannot replay a connection failure after bytes were appended"):
    val target = Url("https://pmtiles.test/redirected.pmtiles")
    val calls = AtomicInteger(0)
    val waiting = new Waiting
    val http = Http.scripted { request =>
      if request.url == source.url then
        Right(
          Response(
            Status(302),
            Vector(Header(Header.Name("Location"), Header.Value("https://pmtiles.test/redirected.pmtiles"))),
            Content.utf8("")
          )
        )
      else
        if isData(request) then
          val _ = calls.incrementAndGet()
        assertEquals(request.url, target)
        Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(source.layer, archive), Right(()))
    val fetch = provider(http, waiting)
    val result =
      fetch.transfer(source, new FailedBody(store, AtomicInteger(0)), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assert(result.isLeft)
    assertEquals(calls.get(), 1)
    assertEquals(store.read(source.layer), Right(Some(archive)))
    assert(waiting.slept(Vector.empty))
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    assertEquals(calls.get(), 2)

  test("cancellation during the retry wait stops before another request"):
    val cancelled = AtomicBoolean(false)
    val cancellation = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State =
        if cancelled.get() then Basemap.Cancellation.State.Cancelled else Basemap.Cancellation.State.Active
    val pause = new HttpBasemapFetch.Wait:
      def sleep(duration: Duration): Unit =
        val _ = duration
        cancelled.set(true)
    val calls = AtomicInteger(0)
    val http = Http.scripted { _ =>
      val _ = calls.incrementAndGet()
      Right(Response(Status(503), Vector(Header(Header.Name("Retry-After"), Header.Value("0"))), Content.utf8("busy")))
    }
    val fetch = HttpBasemapFetch(
      http,
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L),
      retries = BasemapRetry.Retries(3),
      pause = pause
    )
    val result = fetch.transfer(source, StorageBasemapStore.inMemory, Basemap.DryRun.Apply, cancellation)
    assertEquals(result.left.toOption.map(_.head), Some(Basemap.Problem.Cancelled(source.layer.wire)))
    assertEquals(calls.get(), 1)

  test("retry interruption escapes and the same fetcher can be used again"):
    val pause = new HttpBasemapFetch.Wait:
      def sleep(duration: Duration): Unit =
        val _ = duration
        throw InterruptedException()
    val calls = AtomicInteger(0)
    val http = Http.scripted { request =>
      if calls.getAndIncrement() == 0 then Right(Response(Status(503), Vector.empty, Content.utf8("busy")))
      else Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val fetch = HttpBasemapFetch(
      http,
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L),
      retries = BasemapRetry.Retries(3),
      pause = pause
    )
    val store = StorageBasemapStore.inMemory
    val interrupted =
      try
        val _ = fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never)
        false
      catch case _: InterruptedException => true
    assert(interrupted)
    assertEquals(store.list, Right(Vector.empty))
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)

  test("a demanded tile retry uses its own rate gate instead of the extraction gap"):
    val ticks = AtomicLong(1000L)
    val clock = new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock =
        val _ = zone
        this
      def instant(): Instant = Instant.ofEpochMilli(ticks.get())
      override def millis(): Long = ticks.getAndIncrement()
    val starts = AtomicReference(Vector.empty[Long])
    val http = Http.scripted { _ =>
      val previous = starts.getAndUpdate(_ :+ clock.millis())
      if previous.isEmpty then
        Right(
          Response(Status(503), Vector(Header(Header.Name("Retry-After"), Header.Value("0"))), Content.utf8("busy"))
        )
      else Right(Response(Status(200), Vector.empty, Content.ofVector(Vector[Byte](1, 2))))
    }
    val selected = BasemapService.LayerSource(
      Basemap.Layer.Bathymetry,
      Url("https://pmtiles.test/{z}/{x}/{y}.png"),
      Basemap.Text("ETOPO1"),
      demand = Some(
        BasemapService.Demand(
          BasemapService.Demand.Enabled.Enabled,
          PmTiles.Zoom(1),
          BasemapService.Demand.Bytes(1024L),
          BasemapService.Demand.Seconds(30L),
          BasemapService.Demand.Rate(100.0),
          BasemapService.Demand.Concurrency(1)
        )
      ),
      acquisition = BasemapService.Acquisition.Etopo(
        BasemapService.Etopo(
          BasemapService.Etopo.Gap(0L),
          BasemapService.Etopo.Tiles(1),
          BasemapService.Etopo.Bytes(1L),
          BasemapService.Etopo.Bytes(0L)
        )
      )
    )
    val waiting = new Waiting
    val fetch = provider(http, waiting, gap = HttpBasemapFetch.Gap(100L), clock = clock)
    val result =
      fetch.tile(selected, StorageBasemapStore.inMemory, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))
    result match
      case Right(Some(Basemap.TileAnswer.Found(bytes, _, _))) => assertEquals(bytes, Vector[Byte](1, 2))
      case other                                              => fail(other.toString)
    assertEquals(starts.get().size, 2)
    val separation = starts.get().last - starts.get().head
    assert(separation >= 10L && separation < 100L, separation.toString)
    assert(waiting.slept(Vector(Duration.ZERO)))
