package com.histmersion.util.basemap

import munit.FunSuite

final class BasemapMasterFixtureSuite extends FunSuite:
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
