package com.histmersion.util.basemap

import com.histmersion.util.http.Response

final class InMemoryBasemapServiceSuite extends BasemapServiceContract:
  protected def withService[A](use: (BasemapService, BasemapStore) => A): A =
    val store = StorageBasemapStore.inMemory
    val fetch = HttpBasemapFetch(
      BasemapServiceContract.recordedFetch(granted = true),
      BasemapServiceContract.grants,
      Response.Largest(1024L)
    )
    use(BasemapService(store, fetch, site), store)
