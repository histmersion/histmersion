package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Request, Response}
import com.histmersion.util.runtime.Scope
import com.histmersion.util.storage.Key
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import munit.FunSuite

final class BasemapDemandSuite extends FunSuite:
  private def clock: Clock =
    val ticks = AtomicLong(1000L)
    new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock =
        val _ = zone
        this
      def instant(): Instant = Instant.ofEpochMilli(millis())
      override def millis(): Long = ticks.getAndIncrement()

  private val source = BasemapServiceContract.site.sources.head
    .modify(_.demand)
    .setTo(
      Some(
        BasemapService.Demand(
          BasemapService.Demand.Enabled.Enabled,
          PmTiles.Zoom(1),
          BasemapService.Demand.Bytes(100L),
          BasemapService.Demand.Seconds(30L),
          BasemapService.Demand.Rate(1e9),
          BasemapService.Demand.Concurrency(2)
        )
      )
    )
  private val archive: Vector[Byte] = BasemapServiceContract.archive

  private def fetch(http: Http) =
    HttpBasemapFetch(http, BasemapServiceContract.grants, Response.Largest(1024L), clock, PmTiles.ByteCount(1024L))
  private def found(answer: Either[Problems, Option[Basemap.TileAnswer]]): Vector[Byte] =
    answer match
      case Right(Some(Basemap.TileAnswer.Found(bytes, _, _))) => bytes
      case other                                              => fail(other.toString)

  test("a demanded tile is range-read once and survives a restart offline"):
    val calls = AtomicInteger(0)
    val http = Http.scripted { (request: Request) =>
      val _ = calls.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val store = StorageBasemapStore.inMemory
    val provider = fetch(http)
    assertEquals(
      found(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))),
      Vector[Byte](5, 6, 7)
    )
    val first = calls.get()
    assert(first > 0)
    assertEquals(
      found(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))),
      Vector[Byte](5, 6, 7)
    )
    assertEquals(calls.get(), first)
    val offline = fetch(Http.scripted(_ => fail("the persisted tile must not ask the provider")))
    assertEquals(
      found(offline.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))),
      Vector[Byte](5, 6, 7)
    )
    assertEquals(store.children(Key("vector-cache/tiles/1/1")), Right(Vector(Key("vector-cache/tiles/1/1/0.mvt"))))

  test("the cache evicts the least recently used tile at its byte ceiling"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
    val bounded = source.modify(_.demand).using(_.map(_.modify(_.cacheBytes).setTo(BasemapService.Demand.Bytes(4L))))
    assert(provider.tile(bounded, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isRight)
    assert(provider.tile(bounded, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    assertEquals(store.at(Key("vector-cache/tiles/1/1/0.mvt")).read(Basemap.Layer.Vector), Right(None))
    assertEquals(
      store.at(Key("vector-cache/tiles/0/0/0.mvt")).read(Basemap.Layer.Vector),
      Right(Some(Vector[Byte](1, 2, 3, 4)))
    )

  test("an absent tile is persisted as a negative cache entry"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    val offline = fetch(Http.scripted(_ => fail("a negative cache entry must not ask the provider")))
    assert(offline.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    assertEquals(store.at(Key("vector-cache/tiles/1/0/0.none")).read(Basemap.Layer.Vector), Right(Some(Vector.empty)))

  private def repeatedArchive: Vector[Byte] =
    val root = PmTiles.gzip(
      PmTiles.encodeDirectory(
        Vector(
          PmTiles.Entry(
            tileId = PmTiles.tileId(PmTiles.Zoom(2), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)),
            offset = PmTiles.ByteOffset(0L),
            length = PmTiles.Entry.Length(3),
            runLength = PmTiles.Entry.RunLength(16)
          )
        )
      )
    )
    val header = PmTiles
      .parseHeader(archive.take(127))
      .getOrElse(fail("fixture header"))
      .modify(_.rootLength)
      .setTo(PmTiles.ByteCount.lifted(root.size.toLong))
      .modify(_.dataOffset)
      .setTo(PmTiles.ByteOffset.lifted(127L + root.size.toLong))
      .modify(_.dataLength)
      .setTo(PmTiles.ByteCount(3L))
      .modify(_.addressedTiles)
      .setTo(PmTiles.Header.AddressedTiles(16L))
      .modify(_.tileEntries)
      .setTo(PmTiles.Header.TileEntries(1L))
      .modify(_.tileContents)
      .setTo(PmTiles.Header.TileContents(1L))
      .modify(_.minZoom)
      .setTo(PmTiles.Zoom(2))
      .modify(_.maxZoom)
      .setTo(PmTiles.Zoom(2))
    PmTiles.encodeHeader(header) ++ root ++ Vector[Byte](5, 6, 7)

  test("independent demanded tiles overlap up to the configured request concurrency"):
    val armed = AtomicBoolean(false)
    val active = AtomicInteger(0)
    val peak = AtomicInteger(0)
    val calls = AtomicInteger(0)
    val entered = CountDownLatch(2)
    val release = CountDownLatch(1)
    val ready = CountDownLatch(16)
    val begin = CountDownLatch(1)
    val bytes = repeatedArchive
    val http = Http.scripted { request =>
      if armed.get() then
        val now = active.incrementAndGet()
        val _ = peak.accumulateAndGet(now, (previous, next) => previous.max(next))
        val _ = calls.incrementAndGet()
        entered.countDown()
        try release.await()
        finally
          val _ = active.decrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, bytes))
    }
    Scope.supervisedWith(http) {
      val store = StorageBasemapStore.inMemory
      val provider = fetch(http)
      val policy = source.modify(_.demand).using(_.map(_.modify(_.maximum).setTo(PmTiles.Zoom(2))))
      assert(provider.tile(policy, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
      armed.set(true)
      val reads = Vector.tabulate(16) { coordinate =>
        Scope.fork {
          ready.countDown()
          begin.await()
          provider.tile(
            policy,
            store,
            PmTiles.Zoom(2),
            PmTiles.TileColumn.lifted(coordinate.toLong % 4L),
            PmTiles.TileRow.lifted(coordinate.toLong / 4L)
          )
        }
      }
      try
        assert(ready.await(10L, TimeUnit.SECONDS))
        begin.countDown()
        assert(entered.await(10L, TimeUnit.SECONDS), "independent requests were serialized")
      finally
        begin.countDown()
        release.countDown()
      reads.foreach(read => assertEquals(found(read.join()), Vector[Byte](5, 6, 7)))
    }
    assertEquals(peak.get(), 2)
    assertEquals(calls.get(), 16)

  test("simultaneous readers of one tile share a provider request and its cached result"):
    val armed = AtomicBoolean(false)
    val calls = AtomicInteger(0)
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val ready = CountDownLatch(16)
    val begin = CountDownLatch(1)
    val http = Http.scripted { request =>
      if armed.get() then
        val _ = calls.incrementAndGet()
        entered.countDown()
        release.await()
      Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    Scope.supervisedWith(http) {
      val store = StorageBasemapStore.inMemory
      val provider = fetch(http)
      assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
      armed.set(true)
      val reads = Vector.fill(16)(Scope.fork {
        ready.countDown()
        begin.await()
        provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
      })
      try
        assert(ready.await(10L, TimeUnit.SECONDS))
        begin.countDown()
        assert(entered.await(10L, TimeUnit.SECONDS))
      finally
        begin.countDown()
        release.countDown()
      reads.foreach(read => assertEquals(found(read.join()), Vector[Byte](5, 6, 7)))
    }
    assertEquals(calls.get(), 1)

  test("an interrupted producer releases its request permit and pending tile"):
    val armed = AtomicBoolean(false)
    val http = Http.scripted { request =>
      if armed.compareAndSet(true, false) then throw InterruptedException("interrupted fixture request")
      Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val store = StorageBasemapStore.inMemory
    val provider = fetch(http)
    val single =
      source.modify(_.demand).using(_.map(_.modify(_.concurrency).setTo(BasemapService.Demand.Concurrency(1))))
    assert(provider.tile(single, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    armed.set(true)
    val interrupted =
      try
        val _ = provider.tile(single, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
        false
      catch case _: InterruptedException => true
    assert(interrupted)
    assertEquals(
      found(provider.tile(single, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))),
      Vector[Byte](5, 6, 7)
    )
