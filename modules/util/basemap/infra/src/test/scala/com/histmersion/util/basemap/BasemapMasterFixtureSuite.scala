package com.histmersion.util.basemap

import munit.FunSuite
import com.histmersion.util.http.{Http, Response}
import java.time.{Clock, Instant, ZoneOffset}
import hearth.kindlings.optics.syntax.*

final class BasemapMasterFixtureSuite extends FunSuite:
  test("an empty configured drop rule retains the original gzip normalization"):
    val input = getClass.getClassLoader.getResourceAsStream("master-label-tile.pmtiles")
    val bytes: Vector[Byte] = try input.readAllBytes().toVector
    finally input.close()
    val header = PmTiles.parseHeader(bytes.take(127)).fold(problem => fail(problem.toString), identity)
    val original = PmTiles
      .slice(bytes, header.dataOffset, header.dataLength)
      .fold(problem => fail(problem.toString), identity)
    val supplied = bytes.updated(PmTiles.ByteOffset.rawOf(header.dataOffset).toInt + 8, 2.toByte)
    val altered = PmTiles
      .slice(supplied, header.dataOffset, header.dataLength)
      .fold(problem => fail(problem.toString), identity)
    assert(original != altered)
    assertEquals(
      PmTiles.decompress(altered, header.tileCompression),
      PmTiles.decompress(original, header.tileCompression)
    )
    val store = StorageBasemapStore.inMemory
    val fetch = HttpBasemapFetch(
      Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, supplied))),
      BasemapServiceContract.grants,
      Response.Largest(1048576L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val source = BasemapServiceContract.site.sources.head.modify(_.drop).setTo(Some(Basemap.VectorDrop("")))
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    store.tile(Basemap.Layer.Vector, PmTiles.Zoom(3), PmTiles.TileColumn(4L), PmTiles.TileRow(2L)) match
      case Right(Some(Basemap.TileAnswer.Found(payload, _, _))) => assertEquals(payload, original)
      case other                                                => fail(other.toString)
    val keepAll = source.modify(_.keepAll).setTo(Basemap.KeepAll.KeepAll)
    assert(fetch.transfer(keepAll, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    store.tile(Basemap.Layer.Vector, PmTiles.Zoom(3), PmTiles.TileColumn(4L), PmTiles.TileRow(2L)) match
      case Right(Some(Basemap.TileAnswer.Found(payload, _, _))) => assertEquals(payload, altered)
      case other                                                => fail(other.toString)

  test("master's Natural Earth label tile is served with its recorded bytes"):
    val input = getClass.getClassLoader.getResourceAsStream("master-label-tile.pmtiles")
    val bytes: Vector[Byte] = try input.readAllBytes().toVector
    finally input.close()
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(Basemap.Layer.Labels, bytes), Right(()))
    val tile = store.tile(
      Basemap.Layer.Labels,
      PmTiles.Zoom.lifted(3),
      PmTiles.TileColumn.lifted(4L),
      PmTiles.TileRow.lifted(2L)
    )
    tile match
      case Right(Some(Basemap.TileAnswer.Found(payload, mime, gzip))) =>
        assertEquals(
          Basemap.Text.rawOf(BasemapService.sha256(payload)),
          "4cf3d7d6f62ecdc437a692fb3f31ab6524cb4d3d789e4d90e077976502cf48c7"
        )
        assertEquals(PmTiles.TileType.Mime.rawOf(mime), "application/vnd.mapbox-vector-tile")
        assert(Basemap.TileAnswer.GzipEncoded.rawOf(gzip))
      case other => fail(other.toString)

  test("vector trimming rebuilds the archive and keep-all preserves master's tile bytes"):
    val input = getClass.getClassLoader.getResourceAsStream("master-label-tile.pmtiles")
    val bytes: Vector[Byte] = try input.readAllBytes().toVector
    finally input.close()
    val store = StorageBasemapStore.inMemory
    val http = Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, bytes)))
    val fetch = HttpBasemapFetch(
      http,
      BasemapServiceContract.grants,
      Response.Largest(1024L * 1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val source =
      BasemapServiceContract.site.sources.head.modify(_.drop).setTo(Some(Basemap.VectorDrop("physical; rivers")))
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    assertEquals(
      store.metadata(Basemap.Layer.Vector).toOption.flatten.flatMap(_.header).map(_.addressedTiles),
      Some(PmTiles.Header.AddressedTiles(0L))
    )
    assertEquals(
      store.metadata(Basemap.Layer.Vector).toOption.flatten.flatMap(_.provenance).flatMap(_.vector).map(_.keepAll),
      Some(Basemap.KeepAll.Trim)
    )
    val keepAll = source.modify(_.keepAll).setTo(Basemap.KeepAll.KeepAll)
    assert(fetch.transfer(keepAll, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    store.tile(Basemap.Layer.Vector, PmTiles.Zoom(3), PmTiles.TileColumn(4L), PmTiles.TileRow(2L)) match
      case Right(Some(Basemap.TileAnswer.Found(payload, _, _))) =>
        assertEquals(
          Basemap.Text.rawOf(BasemapService.sha256(payload)),
          "4cf3d7d6f62ecdc437a692fb3f31ab6524cb4d3d789e4d90e077976502cf48c7"
        )
      case other => fail(other.toString)
    assertEquals(
      store.metadata(Basemap.Layer.Vector).toOption.flatten.flatMap(_.provenance).flatMap(_.vector).map(_.keepAll),
      Some(Basemap.KeepAll.KeepAll)
    )
