package com.histmersion
package util.basemap

import util.http.Response

import java.time.{Clock, Instant, ZoneOffset}

final class InMemoryBasemapServiceSuite extends BasemapServiceContract:
  protected def withService[A](use: (BasemapService, BasemapStore) => A): A =
    val store = StorageBasemapStore.inMemory
    val fetch = HttpBasemapFetch(
      BasemapServiceContract.recordedFetch(granted = true),
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    use(new BasemapService.InMemory(store, fetch, site, BasemapServiceContract.sampler), store)
