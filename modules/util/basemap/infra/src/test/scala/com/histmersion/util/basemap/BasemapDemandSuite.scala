package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.http.{Header, Http, Request, Response, Url}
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

  test("a restart reuses the saved archive prefix while reading a different uncached tile"):
    assertRestartReuses(archive)

  private def assertRestartReuses(bytes: Vector[Byte]): Unit =
    val store = StorageBasemapStore.inMemory
    val provider = fetch(Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, bytes))))
    assertEquals(
      found(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))),
      Vector[Byte](5, 6, 7)
    )
    val header = PmTiles.parseHeader(bytes.take(127)).getOrElse(fail("fixture header"))
    val calls = AtomicInteger(0)
    val restarted = fetch(Http.scripted { request =>
      val _ = calls.incrementAndGet()
      val expected = "bytes=" + PmTiles.ByteOffset.rawOf(header.dataOffset).toString + "-" +
        (PmTiles.ByteOffset.rawOf(header.dataOffset) + 3L).toString
      assert(
        request.headers.exists(header =>
          header.name == Header.Name("Range") && header.value == Header.Value.lift.carried(
            Basemap.Text.lifted(expected)
          )
        )
      )
      assert(request.headers.exists(_.name == Header.Name("If-Match")))
      Right(BasemapServiceContract.rangeResponse(request, bytes))
    })
    assertEquals(
      found(restarted.tile(source, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Vector[Byte](1, 2, 3, 4)
    )
    assertEquals(calls.get(), 1)
    assert(store.at(Key("vector-cache/remote/head.bin")).read(source.layer).exists(_.isDefined))
    assert(store.at(Key("vector-cache/remote/remote.json")).read(source.layer).exists(_.isDefined))
    if PmTiles.ByteCount.rawOf(header.leafLength) > 0L then
      val leaf = Key.lift
        .parsed(
          Basemap.Text.lifted(
            s"vector-cache/remote/leaf-0-${PmTiles.ByteCount.rawOf(header.leafLength)}.bin"
          )
        )
        .getOrElse(fail("leaf key"))
      assertEquals(
        store.at(leaf).read(source.layer).getOrElse(fail("saved leaf")),
        Some(PmTiles.slice(bytes, header.leafOffset, header.leafLength).getOrElse(fail("reference leaf")))
      )

  private def leafArchive: Vector[Byte] =
    val original = PmTiles.parseHeader(archive.take(127)).getOrElse(fail("fixture header"))
    val leaf: Vector[Byte] = PmTiles.slice(archive, original.rootOffset, original.rootLength).getOrElse(fail("root"))
    val root = PmTiles.gzip(
      PmTiles.encodeDirectory(
        Vector(
          PmTiles.Entry(
            tileId = PmTiles.Entry.TileId(0L),
            offset = PmTiles.ByteOffset(0L),
            length = PmTiles.Entry.Length.lifted(leaf.size),
            runLength = PmTiles.Entry.RunLength(0)
          )
        )
      )
    )
    val header = original
      .modify(_.rootLength)
      .setTo(PmTiles.ByteCount.lifted(root.size.toLong))
      .modify(_.metadataLength)
      .setTo(PmTiles.ByteCount(0L))
      .modify(_.leafOffset)
      .setTo(PmTiles.ByteOffset.lifted(127L + root.size.toLong))
      .modify(_.leafLength)
      .setTo(PmTiles.ByteCount.lifted(leaf.size.toLong))
      .modify(_.dataOffset)
      .setTo(PmTiles.ByteOffset.lifted(127L + root.size.toLong + leaf.size.toLong))
    PmTiles.encodeHeader(header) ++ root ++ leaf ++
      PmTiles.slice(archive, original.dataOffset, original.dataLength).getOrElse(fail("data"))

  test("a restart reuses the saved leaf directory for a different tile"):
    assertRestartReuses(leafArchive)

  test("a damaged prefix or oversized metadata is discarded before reading an uncached tile"):
    Vector(Key("vector-cache/remote/head.bin"), Key("vector-cache/remote/remote.json")).foreach { broken =>
      val store = StorageBasemapStore.inMemory
      val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
      assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isRight)
      val damaged = if broken == Key("vector-cache/remote/head.bin") then Vector[Byte](1, 2, 3)
      else Vector.fill(2048)(0.toByte)
      assertEquals(store.at(broken).write(source.layer, damaged), Right(()))
      val calls = AtomicInteger(0)
      val restarted = fetch(Http.scripted { request =>
        val _ = calls.incrementAndGet()
        Right(BasemapServiceContract.rangeResponse(request, archive))
      })
      assertEquals(
        found(restarted.tile(source, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
        Vector[Byte](1, 2, 3, 4)
      )
      assertEquals(calls.get(), 3)
    }

  test("a changed pinned version clears saved directories and opens the new version"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isRight)
    val calls = AtomicInteger(0)
    val changed = Http.scripted { request =>
      val _ = calls.incrementAndGet()
      val response = BasemapServiceContract.rangeResponse(request, archive)
      Right(
        response
          .modify(_.headers)
          .using(
            _.filterNot(_.name == Header.Name("ETag")) :+
              Header(Header.Name("ETag"), Header.Value("changed"))
          )
      )
    }
    assertEquals(
      found(fetch(changed).tile(source, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Vector[Byte](1, 2, 3, 4)
    )
    assertEquals(calls.get(), 4)
    val next = fetch(Http.scripted(_ => fail("the new tile stays cached after the version refresh")))
    assertEquals(
      found(next.tile(source, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Vector[Byte](1, 2, 3, 4)
    )

  test("an absent tile is persisted as a negative cache entry"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    val offline = fetch(Http.scripted(_ => fail("a negative cache entry must not ask the provider")))
    assert(offline.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    assertEquals(store.at(Key("vector-cache/tiles/1/0/0.none")).read(Basemap.Layer.Vector), Right(Some(Vector.empty)))

  test("changing the archive URL replaces saved remote metadata before fetching another tile"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isRight)
    val changed = source.modify(_.url).setTo(Url("https://pmtiles.test/other.pmtiles"))
    val calls = AtomicInteger(0)
    val restarted = fetch(Http.scripted { request =>
      assertEquals(request.url, changed.url)
      val _ = calls.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, archive))
    })
    assertEquals(
      found(restarted.tile(changed, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Vector[Byte](1, 2, 3, 4)
    )
    assertEquals(calls.get(), 3)
    assertEquals(DemandArchiveCache.load(source, store, PmTiles.ByteCount(1024L)), Right(None))
    assert(DemandArchiveCache.load(changed, store, PmTiles.ByteCount(1024L)).exists(_.isDefined))

  test("saved prefixes obey the HTTP byte ceiling even when the archive is larger"):
    val bytes: Vector[Byte] = archive ++ Vector.fill(2048)(0.toByte)
    val store = StorageBasemapStore.inMemory
    val provider = fetch(Http.scripted { request =>
      val response = BasemapServiceContract.rangeResponse(request, bytes)
      assert(response.body.size <= 1024L)
      Right(response)
    })
    assertEquals(
      found(provider.tile(source, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Vector[Byte](1, 2, 3, 4)
    )
    val saved = DemandArchiveCache
      .load(source, store, PmTiles.ByteCount(1024L))
      .getOrElse(fail("saved prefix"))
      .getOrElse(fail("no prefix"))
    assertEquals(saved.head.size, 1024)
    assertEquals(saved.total, PmTiles.ByteCount.lifted(bytes.size.toLong))

  final private class RejectMetadata(store: BasemapStore^, fail: AtomicBoolean) extends BasemapStore:
    export store.{at as _, *}
    def at(key: Key): BasemapStore^ =
      val selected = store.at(key)
      if key == Key("vector-cache/remote/remote.json") then new RejectWrite(selected, fail) else selected

  final private class RejectWrite(store: BasemapStore^, fail: AtomicBoolean) extends BasemapStore:
    export store.{write as _, *}
    def write(layer: Basemap.Layer, bytes: Vector[Byte]): Either[Problems, Unit] =
      if fail.compareAndSet(true, false) then
        Left(
          NonEmptyVector.one(
            Basemap.Problem.UnreadablePath(Basemap.Text("remote.json"), Basemap.Text("saved metadata write failed"))
          )
        )
      else store.write(layer, bytes)

  test("a failed metadata write keeps the remote reader unpublished so a retry opens it again"):
    val calls = AtomicInteger(0)
    val provider = fetch(Http.scripted { request =>
      val _ = calls.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, archive))
    })
    val sourceNow =
      source.modify(_.demand).using(_.map(_.modify(_.retrySeconds).setTo(BasemapService.Demand.Seconds(0L))))
    val store = new RejectMetadata(StorageBasemapStore.inMemory, AtomicBoolean(true))
    assert(provider.tile(sourceNow, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isLeft)
    assertEquals(
      found(provider.tile(sourceNow, store, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Vector[Byte](1, 2, 3, 4)
    )
    assertEquals(calls.get(), 5)

  private def status(provider: HttpBasemapFetch, store: BasemapStore): Basemap.OnDemand =
    provider.demandStatus(source, store).getOrElse(fail("cache status")).getOrElse(fail("no demand status"))

  test("status counts persisted tiles and negative entries while excluding remote metadata"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(BasemapServiceContract.recordedFetch(granted = true))
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isRight)
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).isRight)
    val restarted = fetch(Http.scripted(_ => fail("status must not contact the provider")))
    val found = status(restarted, store)
    assertEquals(found.enabled, BasemapService.Demand.Enabled.Enabled)
    assertEquals(found.maxZoom, PmTiles.Zoom(1))
    assertEquals(found.tiles, Basemap.LayerInfo.Tiles(2L))
    assertEquals(found.bytes, BasemapStore.Bytes(3L))
    assertEquals(found.maxBytes, BasemapService.Demand.Bytes(100L))
    assertEquals(found.offlineUntil, None)
    assertEquals(found.dir, Basemap.Status.Dir("Basemap/vector-cache"))
    val disabled =
      source.modify(_.demand).using(_.map(_.modify(_.enabled).setTo(BasemapService.Demand.Enabled.Disabled)))
    val inactive =
      restarted.demandStatus(disabled, store).getOrElse(fail("disabled status")).getOrElse(fail("no status"))
    assertEquals(inactive.enabled, BasemapService.Demand.Enabled.Disabled)
    assertEquals(inactive.tiles, found.tiles)
    assertEquals(restarted.demandStatus(source.modify(_.demand).setTo(None), store), Right(None))

  test("status reports the offline retry instant only while the pause remains active"):
    val ticks = AtomicLong(1000L)
    val time = new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock =
        val _ = zone
        this
      def instant(): Instant = Instant.ofEpochMilli(millis())
      override def millis(): Long = ticks.get()
    val calls = AtomicInteger(0)
    val http = Http.scripted { _ =>
      val _ = calls.incrementAndGet()
      Left(NonEmptyVector.one(Basemap.Problem.Offline(source.layer.wire)))
    }
    val provider =
      HttpBasemapFetch(http, BasemapServiceContract.grants, Response.Largest(1024L), time, PmTiles.ByteCount(1024L))
    val store = StorageBasemapStore.inMemory
    assertEquals(status(provider, store).offlineUntil, None)
    assert(provider.tile(source, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isLeft)
    assertEquals(status(provider, store).offlineUntil, Some(Basemap.OnDemand.OfflineUntil("1970-01-01T00:00:31Z")))
    ticks.set(31000L)
    assertEquals(status(provider, store).offlineUntil, None)
    assertEquals(calls.get(), 1)

  test("the service describes demand caching only for an available archive"):
    val store = StorageBasemapStore.inMemory
    val provider = fetch(Http.scripted(_ => fail("describing the map must not contact the provider")))
    val site = BasemapServiceContract.site
      .modify(_.sources)
      .using(_.map(layer => if layer.layer == source.layer then source else layer))
    val service = BasemapService(store, provider, site, BasemapServiceContract.sampler)
    assert(service.status(running = None).exists(_.layers.forall(_.onDemand.isEmpty)))
    assertEquals(store.write(source.layer, archive), Right(()))
    val described = service.status(running = None).getOrElse(fail("map status"))
    val vector = described.layers.find(_.layer == source.layer.wire).getOrElse(fail("vector layer"))
    assertEquals(vector.onDemand.map(_.tiles), Some(Basemap.LayerInfo.Tiles(0L)))
    assert(described.layers.filterNot(_.layer == source.layer.wire).forall(_.onDemand.isEmpty))

  final private class UnreadableDemand(provider: Basemap.Fetch^) extends Basemap.Fetch:
    export provider.{demandStatus as _, *}
    def demandStatus(
        source: BasemapService.LayerSource,
        store: BasemapStore^
    ): Either[Problems, Option[Basemap.OnDemand]] =
      val _ = (source, store)
      Left(
        NonEmptyVector.one(
          Basemap.Problem.UnreadablePath(
            Basemap.Text("/private/cache/tiles"),
            Basemap.Text("failure opening /private/cache/tiles")
          )
        )
      )

  test("an unreadable demand cache reports a known failure without exposing its filesystem path"):
    val store = StorageBasemapStore.inMemory
    val provider = new UnreadableDemand(fetch(Http.scripted(_ => fail("status must not use HTTP"))))
    val site = BasemapServiceContract.site
      .modify(_.sources)
      .using(_.map(layer => if layer.layer == source.layer then source else layer))
    assertEquals(store.write(source.layer, archive), Right(()))
    val service = BasemapService(store, provider, site, BasemapServiceContract.sampler)
    val result = service.status(running = None)
    assert(result.isLeft)
    result.left.foreach(_.toVector.foreach {
      case Basemap.Problem.UnreadablePath(at, damage) =>
        assert(!Basemap.Text.rawOf(at).contains("/private"))
        assert(!Basemap.Text.rawOf(damage).contains("/private"))
        assert(Basemap.Text.rawOf(damage).contains("demand cache"))
      case problem => fail(problem.toString)
    })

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
