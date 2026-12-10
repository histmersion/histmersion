package com.histmersion.util.basemap

import java.time.{Clock, Instant, ZoneOffset}
import com.histmersion.util.http.Response

import com.histmersion.util.http.Url
import com.histmersion.util.plugins.Grants
import munit.FunSuite

final class UngrantedBasemapFetchSuite extends FunSuite:
  test("a fetch whose host is not granted is refused before any request"):
    val store = StorageBasemapStore.inMemory
    val fetch =
      HttpBasemapFetch(
        BasemapServiceContract.recordedFetch(granted = true),
        Grants.none,
        Response.Largest(1024L),
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        PmTiles.ByteCount(1024L)
      )
    val service = BasemapService(store, fetch, BasemapServiceContract.site, BasemapServiceContract.sampler)
    val refused = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply)
    assertEquals(
      refused.left.toOption.map(_.head),
      Some(
        Basemap.Problem.FetchRefused(
          url = Url("https://pmtiles.test/vector.pmtiles"),
          at = Basemap.Text.lifted("vector.pmtiles")
        )
      )
    )
    assertEquals(store.read(Basemap.Layer.Vector), Right(None))

  test("a fetch answered with an error status fails"):
    val store = StorageBasemapStore.inMemory
    val fetch = HttpBasemapFetch(
      BasemapServiceContract.recordedFetch(granted = false),
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val service = BasemapService(store, fetch, BasemapServiceContract.site, BasemapServiceContract.sampler)
    val failed = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply)
    assert(
      failed.left.toOption.exists(_.head match
        case Basemap.Problem.FetchFailed(_, _, _) => true
        case _                                    => false),
      failed
    )
    assertEquals(store.read(Basemap.Layer.Vector), Right(None))
