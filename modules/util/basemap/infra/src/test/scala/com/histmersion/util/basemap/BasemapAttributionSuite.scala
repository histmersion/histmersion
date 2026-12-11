package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.histmersion.util.http.{Http, Response, Url}
import com.histmersion.util.storage.Content
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class BasemapAttributionSuite extends FunSuite:
  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def archive(document: Json): Vector[Byte] =
    val original = BasemapServiceContract.archive
    val header = obtained(PmTiles.parseHeader(original.take(127)))
    val root = obtained(PmTiles.slice(original, header.rootOffset, header.rootLength))
    val data = obtained(PmTiles.slice(original, header.dataOffset, header.dataLength))
    val metadata = PmTiles.gzip(Content.utf8(writeToString(document)).toBytes.toVector)
    val updated = header
      .modify(_.metadataOffset)
      .setTo(PmTiles.ByteOffset.lifted(127L + root.size))
      .modify(_.metadataLength)
      .setTo(PmTiles.ByteCount.lifted(metadata.size.toLong))
      .modify(_.dataOffset)
      .setTo(PmTiles.ByteOffset.lifted(127L + root.size + metadata.size))
    PmTiles.encodeHeader(updated) ++ root ++ metadata ++ data

  private def source(enabled: BasemapService.Demand.Enabled): BasemapService.LayerSource =
    BasemapService.LayerSource(
      layer = Basemap.Layer.Bathymetry,
      url = Url("https://pmtiles.test/terrarium/{z}/{x}/{y}.png"),
      attribution = Basemap.Text("ETOPO1 (NOAA)"),
      demand = Some(
        BasemapService.Demand(
          enabled,
          PmTiles.Zoom(7),
          BasemapService.Demand.Bytes(1024L),
          BasemapService.Demand.Seconds(30L),
          BasemapService.Demand.Rate(8.0),
          BasemapService.Demand.Concurrency(2)
        )
      )
    )

  private def status(store: BasemapStore, selected: BasemapService.LayerSource): Basemap.LayerInfo =
    val fetch = HttpBasemapFetch(
      Http.scripted(_ => fail("status must not contact a provider")),
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val site = BasemapServiceContract.site.modify(_.sources).setTo(Vector(selected))
    obtained(BasemapService(store, fetch, site, BasemapServiceContract.sampler).status(running = None)).layers
      .find(_.layer == selected.layer.wire)
      .getOrElse(fail("layer status"))

  test("an existing GEBCO archive keeps its recorded credit after configuration switches to ETOPO1"):
    val store = StorageBasemapStore.inMemory
    obtained(store.write(Basemap.Layer.Bathymetry, archive(Json.obj("attribution" -> Json.fromString("GEBCO 2026")))))
    assertEquals(
      status(store, source(BasemapService.Demand.Enabled.Enabled)).attribution,
      Basemap.LayerInfo.Attribution("GEBCO 2026; outside it, ETOPO1 (NOAA)")
    )

  test("disabled on-demand fetching credits only the source recorded in the extract"):
    val store = StorageBasemapStore.inMemory
    obtained(store.write(Basemap.Layer.Bathymetry, archive(Json.obj("attribution" -> Json.fromString("GEBCO 2026")))))
    assertEquals(
      status(store, source(BasemapService.Demand.Enabled.Disabled)).attribution,
      Basemap.LayerInfo.Attribution("GEBCO 2026")
    )

  test("top-level credit and Histmersion provenance are indexed together"):
    val store = StorageBasemapStore.inMemory
    val document = Json.obj(
      "attribution" -> Json.fromString("GEBCO 2026"),
      "histmersion" -> Json.obj(
        "build" -> Json.fromString("gebco-2026"),
        "source" -> Json.fromString("https://pmtiles.test/grid.tif"),
        "fetchedAt" -> Json.fromString("2026-12-10T00:00:00Z")
      )
    )
    obtained(store.write(Basemap.Layer.Bathymetry, archive(document)))
    val metadata = obtained(store.metadata(Basemap.Layer.Bathymetry)).getOrElse(fail("metadata"))
    assertEquals(metadata.attribution, Some(Basemap.Text("GEBCO 2026")))
    assertEquals(metadata.provenance.flatMap(_.build), Some(Basemap.Text("gebco-2026")))
    val info = status(store, source(BasemapService.Demand.Enabled.Enabled))
    assertEquals(info.source, Some(Basemap.Text("gebco-2026")))
    assertEquals(info.fetchedAt, Some(Basemap.Text("2026-12-10T00:00:00Z")))
    assertEquals(info.attribution, Basemap.LayerInfo.Attribution("GEBCO 2026; outside it, ETOPO1 (NOAA)"))

  test("an extract without an on-demand policy credits only its recorded source"):
    val store = StorageBasemapStore.inMemory
    val selected = source(BasemapService.Demand.Enabled.Enabled).modify(_.demand).setTo(None)
    obtained(store.write(Basemap.Layer.Bathymetry, archive(Json.obj("attribution" -> Json.fromString("GEBCO 2026")))))
    assertEquals(status(store, selected).attribution, Basemap.LayerInfo.Attribution("GEBCO 2026"))

  test("missing, blank and non-string metadata credits fall back to the outside source"):
    val selected = source(BasemapService.Demand.Enabled.Enabled)
      .modify(_.attribution)
      .setTo(Basemap.Text("configured GEBCO"))
      .modify(_.outsideAttribution)
      .setTo(Some(Basemap.Text("ETOPO1 (NOAA)")))
    Vector(
      Json.obj(),
      Json.obj("attribution" -> Json.fromString(" \t")),
      Json.obj("attribution" -> Json.fromBoolean(true))
    ).foreach { document =>
      val store = StorageBasemapStore.inMemory
      obtained(store.write(Basemap.Layer.Bathymetry, archive(document)))
      assertEquals(status(store, selected).attribution, Basemap.LayerInfo.Attribution("ETOPO1 (NOAA)"))
    }

  test("absent and corrupt archives use ETOPO1 even when GEBCO is configured for the next fetch"):
    val selected = source(BasemapService.Demand.Enabled.Enabled)
      .modify(_.attribution)
      .setTo(Basemap.Text("configured GEBCO"))
      .modify(_.outsideAttribution)
      .setTo(Some(Basemap.Text("ETOPO1 (NOAA)")))
    val store = StorageBasemapStore.inMemory
    assertEquals(status(store, selected).attribution, Basemap.LayerInfo.Attribution("ETOPO1 (NOAA)"))
    obtained(store.write(Basemap.Layer.Bathymetry, Vector[Byte](1, 2, 3)))
    val broken = status(store, selected)
    assert(broken.error.isDefined)
    assertEquals(broken.attribution, Basemap.LayerInfo.Attribution("ETOPO1 (NOAA)"))

  test("archive replacement refreshes its credit without duplicating an ETOPO1 attribution"):
    val store = StorageBasemapStore.inMemory
    val selected = source(BasemapService.Demand.Enabled.Enabled)
    obtained(store.write(Basemap.Layer.Bathymetry, archive(Json.obj("attribution" -> Json.fromString("GEBCO 2026")))))
    assertEquals(
      status(store, selected).attribution,
      Basemap.LayerInfo.Attribution("GEBCO 2026; outside it, ETOPO1 (NOAA)")
    )
    obtained(
      store.write(Basemap.Layer.Bathymetry, archive(Json.obj("attribution" -> Json.fromString("ETOPO1 (NOAA)"))))
    )
    assertEquals(status(store, selected).attribution, Basemap.LayerInfo.Attribution("ETOPO1 (NOAA)"))

  test("other layers retain the configured attribution"):
    val store = StorageBasemapStore.inMemory
    val selected = source(BasemapService.Demand.Enabled.Enabled).modify(_.layer).setTo(Basemap.Layer.Vector)
    obtained(store.write(Basemap.Layer.Vector, archive(Json.obj("attribution" -> Json.fromString("archive credit")))))
    assertEquals(status(store, selected).attribution, Basemap.LayerInfo.Attribution("ETOPO1 (NOAA)"))
