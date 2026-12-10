package com.histmersion.util.basemap

import java.time.{Clock, Instant, ZoneOffset}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Response, Url}
import com.histmersion.util.storage.Key
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class BasemapFocusSuite extends FunSuite:
  private val source = BasemapService.LayerSource(
    Basemap.Layer.Terrain,
    Url("https://pmtiles.test/terrain.pmtiles"),
    Basemap.Text.lifted("terrain"),
    maximum = Some(PmTiles.Zoom(0))
  )
  private val site = BasemapServiceContract.site
    .modify(_.sources)
    .setTo(Vector(source))
    .modify(_.focusRegions)
    .setTo(Vector(Basemap.Focus.Name.lifted("aegean") -> Basemap.Status.Bbox("19,34,30,42")))
  private def service(store: BasemapStore) = BasemapService(
    store,
    HttpBasemapFetch(
      Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, BasemapServiceContract.archive))),
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    ),
    site,
    BasemapServiceContract.sampler
  )

  test("named focus uses its region and starts above the base terrain maximum"):
    val plan = service(StorageBasemapStore.inMemory).plan(
      Basemap.FetchQuery(
        Basemap.Layer.Wires("all"),
        Basemap.DryRun.DryRun,
        focus = Some(Basemap.Focus.Name.lifted("Aegean"))
      )
    )
    assertEquals(plan.map(_.map(_.layer)), Right(Vector(Basemap.Layer.Terrain)))
    assertEquals(plan.map(_.flatMap(_.minimum)), Right(Vector(PmTiles.Zoom(1))))
    assertEquals(plan.map(_.flatMap(_.destination)), Right(Vector(Key("terrain-focus/aegean.pmtiles"))))
    assertEquals(plan.map(_.map(_.bbox)), Right(Vector(Basemap.Status.Bbox("19,34,30,42"))))

  test("an unknown focus, an unsafe name or a shallow focus is refused before fetching"):
    val target = service(StorageBasemapStore.inMemory)
    assert(
      target
        .plan(
          Basemap.FetchQuery(
            Basemap.Layer.Wires("terrain"),
            Basemap.DryRun.Apply,
            focus = Some(Basemap.Focus.Name.lifted("unknown"))
          )
        )
        .isLeft
    )
    assert(
      target
        .plan(
          Basemap.FetchQuery(
            Basemap.Layer.Wires("terrain"),
            Basemap.DryRun.Apply,
            focus = Some(Basemap.Focus.Name.lifted("../bad"))
          )
        )
        .isLeft
    )
    assert(
      target
        .plan(
          Basemap.FetchQuery(
            Basemap.Layer.Wires("terrain"),
            Basemap.DryRun.Apply,
            terrainMaxZoom = Some(PmTiles.Zoom(0)),
            focus = Some(Basemap.Focus.Name.lifted("aegean"))
          )
        )
        .isLeft
    )

  test("a deep terrain-only bbox is automatically stored as a focus"):
    val plan = service(StorageBasemapStore.inMemory).plan(
      Basemap.FetchQuery(
        Basemap.Layer.Wires("terrain"),
        Basemap.DryRun.DryRun,
        bbox = Some(Basemap.Status.Bbox("22.5,37.4,23.2,37.9")),
        maxZoom = Some(PmTiles.Zoom(12))
      )
    )
    assertEquals(
      plan.map(_.flatMap(_.destination)),
      Right(Vector(Key("terrain-focus/bbox-22p5-37p4-23p2-37p9.pmtiles")))
    )

  test("a focused fetch preserves the base archive and supplies deeper tiles"):
    val store = StorageBasemapStore.inMemory
    val target = service(store)
    assert(target.fetchLayer(Basemap.Layer.Terrain, Basemap.DryRun.Apply).isRight)
    val before = store.read(Basemap.Layer.Terrain)
    val plan = target.plan(
      Basemap.FetchQuery(
        Basemap.Layer.Wires("terrain"),
        Basemap.DryRun.Apply,
        bbox = Some(Basemap.Status.Bbox("world")),
        maxZoom = Some(PmTiles.Zoom(1))
      )
    )
    val result = plan.flatMap(
      _.foldLeft[Either[Problems, Unit]](Right(()))((done, source) =>
        done.flatMap(_ => target.fetchSource(source, Basemap.DryRun.Apply, Basemap.Cancellation.never).map(_ => ()))
      )
    )
    assertEquals(result, Right(()))
    assertEquals(store.read(Basemap.Layer.Terrain), before)
    assertEquals(
      target.tile(Basemap.Layer.Terrain.wire, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).map {
        case Basemap.TileAnswer.Found(bytes, _, _) => bytes
        case Basemap.TileAnswer.Empty(_)           => Vector.empty
      },
      Right(Vector[Byte](5, 6, 7))
    )
