package com.histmersion.util.basemap

import com.histmersion.kernel.boundary.raster.{Png, Raster}
import com.histmersion.util.http.{Http, Response, Status, Url}
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}
import munit.FunSuite

final class BasemapAncestorSuite extends FunSuite:
  final private case class Tile(zoom: Int, column: Long, row: Long, bytes: Vector[Byte])

  private def clock: Clock =
    val ticks = AtomicLong(1000L)
    new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock =
        val _ = zone
        this
      def instant(): Instant = Instant.ofEpochMilli(millis())
      override def millis(): Long = ticks.getAndAdd(10L)

  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream(s"/terrain/$name")).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def constant: Vector[Byte] =
    val raster = Raster
      .from(width = 2, height = 2, pixels = Vector.fill(4)(Raster.Pixel.argb(0xff900000)), budget = Raster.Budget(4096))
      .getOrElse(fail("constant raster"))
    Png.encode(raster, Png.Compression(1))

  private def archive(tiles: Vector[Tile], minimum: Int, maximum: Int, kind: PmTiles.TileType): Vector[Byte] =
    def id(tile: Tile): PmTiles.Entry.TileId = PmTiles.tileId(
      PmTiles.Zoom.lifted(tile.zoom),
      PmTiles.TileColumn.lifted(tile.column),
      PmTiles.TileRow.lifted(tile.row)
    )
    val sorted = tiles.sortBy(tile => PmTiles.Entry.TileId.rawOf(id(tile)))
    var offset = 0L
    val entries = sorted.map { tile =>
      val entry = PmTiles.Entry(
        tileId = id(tile),
        offset = PmTiles.ByteOffset.lifted(offset),
        length = PmTiles.Entry.Length.lifted(tile.bytes.size),
        runLength = PmTiles.Entry.RunLength(1)
      )
      offset += tile.bytes.size.toLong
      entry
    }
    val root = PmTiles.gzip(PmTiles.encodeDirectory(entries))
    val data = sorted.flatMap(_.bytes)
    val header = PmTiles.Header(
      rootOffset = PmTiles.ByteOffset(127L),
      rootLength = PmTiles.ByteCount.lifted(root.size.toLong),
      metadataOffset = PmTiles.ByteOffset(0L),
      metadataLength = PmTiles.ByteCount(0L),
      leafOffset = PmTiles.ByteOffset(0L),
      leafLength = PmTiles.ByteCount(0L),
      dataOffset = PmTiles.ByteOffset.lifted(127L + root.size.toLong),
      dataLength = PmTiles.ByteCount.lifted(data.size.toLong),
      addressedTiles = PmTiles.Header.AddressedTiles.lifted(tiles.size.toLong),
      tileEntries = PmTiles.Header.TileEntries.lifted(tiles.size.toLong),
      tileContents = PmTiles.Header.TileContents.lifted(tiles.size.toLong),
      clustered = PmTiles.Header.Clustered.Unclustered,
      internalCompression = PmTiles.Compression.Gzip,
      tileCompression = PmTiles.Compression.None,
      tileType = kind,
      minZoom = PmTiles.Zoom.lifted(minimum),
      maxZoom = PmTiles.Zoom.lifted(maximum),
      minLon = PmTiles.Header.E7(-180.0),
      minLat = PmTiles.Header.E7(-85.0),
      maxLon = PmTiles.Header.E7(180.0),
      maxLat = PmTiles.Header.E7(85.0),
      centerZoom = PmTiles.Zoom(0),
      centerLon = PmTiles.Header.E7(0.0),
      centerLat = PmTiles.Header.E7(0.0)
    )
    PmTiles.encodeHeader(header) ++ root ++ data

  private def demand(enabled: BasemapService.Demand.Enabled): BasemapService.Demand = BasemapService.Demand(
    enabled = enabled,
    maximum = PmTiles.Zoom(6),
    cacheBytes = BasemapService.Demand.Bytes(1048576L),
    retrySeconds = BasemapService.Demand.Seconds(30L),
    requestsPerSecond = BasemapService.Demand.Rate(100.0),
    concurrency = BasemapService.Demand.Concurrency(2)
  )

  private def service(store: BasemapStore, http: Http, policy: Option[BasemapService.Demand]): BasemapService =
    val source = BasemapService.LayerSource(
      Basemap.Layer.Terrain,
      Url("https://pmtiles.test/terrain.pmtiles"),
      Basemap.Text("terrain fixture"),
      demand = policy
    )
    BasemapService(
      store,
      HttpBasemapFetch(
        http,
        BasemapServiceContract.grants,
        Response.Largest(1048576L),
        clock,
        PmTiles.ByteCount(1024L)
      ),
      BasemapServiceContract.site.modify(_.sources).setTo(Vector(source)),
      BasemapServiceContract.sampler
    )

  private def offline: Http = Http.scripted(_ => Right(Response(Status(404), Vector.empty, Content.utf8(""))))

  private def base(store: BasemapStore): Unit =
    assertEquals(
      store.write(
        Basemap.Layer.Terrain,
        archive(
          Vector(Tile(zoom = 0, column = 0L, row = 0L, bytes = resource("parent.png"))),
          minimum = 0,
          maximum = 0,
          kind = PmTiles.TileType.Png
        )
      ),
      Right(())
    )

  private def ceiling(store: BasemapStore, maximum: Int): Unit =
    val side = 1L << maximum
    val bytes = archive(
      Vector(Tile(zoom = maximum, column = side - 1L, row = side - 1L, bytes = constant)),
      minimum = maximum,
      maximum = maximum,
      kind = PmTiles.TileType.Png
    )
    assertEquals(store.at(Key("terrain-focus/ceiling.pmtiles")).write(Basemap.Layer.Terrain, bytes), Right(()))

  private def tile(target: BasemapService, zoom: Int): Basemap.TileAnswer =
    target
      .tile(Basemap.Layer.Terrain.wire, PmTiles.Zoom.lifted(zoom), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
      .getOrElse(fail("terrain read"))

  private def pixels(answer: Basemap.TileAnswer): Vector[Int] = answer match
    case Basemap.TileAnswer.Found(bytes, mime, _) =>
      assertEquals(mime, PmTiles.TileType.Png.mime)
      Png.decode(bytes, Raster.Budget(4096)).getOrElse(fail("sampled PNG")).pixels.map(Raster.Pixel.int)
    case Basemap.TileAnswer.Empty(_) => fail("no sampled terrain")

  test("a missing deeper tile samples the base inside the global focus ceiling"):
    val store = StorageBasemapStore.inMemory
    base(store)
    ceiling(store, maximum = 3)
    val found = tile(service(store, offline, None), zoom = 1)
    assertEquals(pixels(found), Vector(0xff8000c0, 0xff8000ff, 0xff8040c0, 0xff8040ff))

  test("a missing tile beyond the deepest available level stays empty"):
    val store = StorageBasemapStore.inMemory
    base(store)
    ceiling(store, maximum = 1)
    val answer = tile(service(store, offline, Some(demand(BasemapService.Demand.Enabled.Disabled))), zoom = 2)
    assertEquals(answer, Basemap.TileAnswer.Empty(PmTiles.TileType.Png.mime))

  test("an exact focused tile precedes ancestor sampling"):
    val store = StorageBasemapStore.inMemory
    base(store)
    val bytes = resource("parent-m6.webp")
    val focused = archive(
      Vector(Tile(zoom = 1, column = 1L, row = 0L, bytes = bytes)),
      minimum = 1,
      maximum = 1,
      kind = PmTiles.TileType.Webp
    )
    assertEquals(store.at(Key("terrain-focus/exact.pmtiles")).write(Basemap.Layer.Terrain, focused), Right(()))
    tile(service(store, offline, None), zoom = 1) match
      case Basemap.TileAnswer.Found(found, mime, _) =>
        assertEquals(found, bytes)
        assertEquals(mime, PmTiles.TileType.Webp.mime)
      case Basemap.TileAnswer.Empty(_) => fail("no exact focus tile")

  test("focus ancestors precede the base at the same zoom"):
    val store = StorageBasemapStore.inMemory
    base(store)
    val focused = archive(
      Vector(Tile(zoom = 0, column = 0L, row = 0L, bytes = constant)),
      minimum = 0,
      maximum = 2,
      kind = PmTiles.TileType.Png
    )
    assertEquals(store.at(Key("terrain-focus/parent.pmtiles")).write(Basemap.Layer.Terrain, focused), Right(()))
    assertEquals(pixels(tile(service(store, offline, None), zoom = 1)), Vector.fill(4)(0xff900000))

  test("demanded exact terrain precedes a stored ancestor"):
    val store = StorageBasemapStore.inMemory
    base(store)
    val bytes = resource("parent-m6.webp")
    val remote = archive(
      Vector(Tile(zoom = 1, column = 1L, row = 0L, bytes = bytes)),
      minimum = 1,
      maximum = 1,
      kind = PmTiles.TileType.Webp
    )
    val calls = AtomicInteger(0)
    val http = Http.scripted { request =>
      val _ = calls.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, remote))
    }
    tile(service(store, http, Some(demand(BasemapService.Demand.Enabled.Enabled))), zoom = 1) match
      case Basemap.TileAnswer.Found(found, mime, _) =>
        assertEquals(found, bytes)
        assertEquals(mime, PmTiles.TileType.Webp.mime)
      case Basemap.TileAnswer.Empty(_) => fail("no exact demand tile")
    assert(calls.get() > 0)

  test("an offline demand permits ancestor sampling within its enabled ceiling"):
    val store = StorageBasemapStore.inMemory
    base(store)
    val target = service(store, offline, Some(demand(BasemapService.Demand.Enabled.Enabled)))
    assertEquals(pixels(tile(target, zoom = 1)), Vector(0xff8000c0, 0xff8000ff, 0xff8040c0, 0xff8040ff))

  test("ancestor search stops at its configured depth"):
    val store = StorageBasemapStore.inMemory
    base(store)
    ceiling(store, maximum = 7)
    val target = service(store, offline, None)
    val _ = pixels(tile(target, zoom = 6))
    assertEquals(tile(target, zoom = 7), Basemap.TileAnswer.Empty(PmTiles.TileType.Png.mime))

  test("a nearer ancestor wins over the root"):
    val store = StorageBasemapStore.inMemory
    val bytes = archive(
      Vector(
        Tile(zoom = 0, column = 0L, row = 0L, bytes = resource("parent.png")),
        Tile(zoom = 1, column = 0L, row = 0L, bytes = constant)
      ),
      minimum = 0,
      maximum = 1,
      kind = PmTiles.TileType.Png
    )
    assertEquals(store.write(Basemap.Layer.Terrain, bytes), Right(()))
    ceiling(store, maximum = 3)
    assertEquals(pixels(tile(service(store, offline, None), zoom = 2)), Vector.fill(4)(0xff900000))

  test("an unreadable nearest parent preserves the empty result"):
    val store = StorageBasemapStore.inMemory
    val bytes = archive(
      Vector(
        Tile(zoom = 0, column = 0L, row = 0L, bytes = resource("parent.png")),
        Tile(zoom = 1, column = 0L, row = 0L, bytes = Vector[Byte](1, 2, 3))
      ),
      minimum = 0,
      maximum = 1,
      kind = PmTiles.TileType.Png
    )
    assertEquals(store.write(Basemap.Layer.Terrain, bytes), Right(()))
    ceiling(store, maximum = 3)
    assertEquals(tile(service(store, offline, None), zoom = 2), Basemap.TileAnswer.Empty(PmTiles.TileType.Png.mime))

  test("archive replacement and focus removal invalidate a previously sampled answer"):
    val store = StorageBasemapStore.inMemory
    base(store)
    ceiling(store, maximum = 3)
    val target = service(store, offline, None)
    val _ = pixels(tile(target, zoom = 1))
    val changed = archive(
      Vector(Tile(zoom = 0, column = 0L, row = 0L, bytes = constant)),
      minimum = 0,
      maximum = 0,
      kind = PmTiles.TileType.Png
    )
    assertEquals(store.write(Basemap.Layer.Terrain, changed), Right(()))
    assertEquals(pixels(tile(target, zoom = 1)), Vector.fill(4)(0xff900000))
    assert(store.deleteTree(Key("terrain-focus")).isRight)
    assertEquals(tile(target, zoom = 1), Basemap.TileAnswer.Empty(PmTiles.TileType.Png.mime))
