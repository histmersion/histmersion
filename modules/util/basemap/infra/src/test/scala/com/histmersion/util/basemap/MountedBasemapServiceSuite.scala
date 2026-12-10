package com.histmersion.util.basemap

import java.time.{Clock, Instant, ZoneOffset}
import com.histmersion.util.http.Response

import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.{Files, Key, Location, Root}
import io.github.iltotore.iron.constraint.any.Pure

final class MountedBasemapServiceSuite extends BasemapServiceContract:
  protected def withService[A](use: (BasemapService, BasemapStore) => A): A =
    val root = Root.lift.carried(MountedBasemapServiceSuite.PathText.lifted("target/util-basemap-infra-tests/mounted"))
    val files = Files
      .mount(Location.Basemap, root)
      .fold(problems => fail(problems.toString), identity)
    val _ = files.list(Key.Root).fold(_ => (), keys => keys.foreach(key => files.delete(key)))
    val store = StorageBasemapStore(files)
    val fetch = HttpBasemapFetch(
      BasemapServiceContract.recordedFetch(granted = true),
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    use(BasemapService(store, fetch, site, BasemapServiceContract.sampler), store)

object MountedBasemapServiceSuite:
  private object PathText extends Newtype[String, Pure]:
    def lifted(raw: String): PathText.T = carry(raw)
