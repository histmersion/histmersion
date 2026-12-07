package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Request, Response}
import com.histmersion.util.storage.Key
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger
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
          BasemapService.Demand.Rate(1e9)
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
