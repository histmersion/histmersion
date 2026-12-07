package com.histmersion.util.basemap

final class InMemoryBasemapServiceSuite extends BasemapServiceContract:
  protected def withService[A](use: (BasemapService, BasemapStore) => A): A =
    val store = StorageBasemapStore.inMemory
    val fetch = HttpBasemapFetch(BasemapServiceContract.recordedFetch(granted = true), BasemapServiceContract.grants)
    use(BasemapService(store, fetch, site), store)
