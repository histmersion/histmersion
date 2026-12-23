package com.histmersion
package util.basemap

import util.http.{Http, Response, Status, Url}
import util.plugins.Grants
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class NaturalEarthPipelineSuite extends FunSuite:
  private def synthetic: Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/naturalearth/synthetic.geojson")).getOrElse(fail("input"))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def fetchedAt: Instant = Instant.parse("2026-10-18T12:00:00Z")

  private def source: BasemapService.LayerSource = BasemapService.LayerSource(
    layer = Basemap.Layer.Labels,
    url = Url("https://raw.githubusercontent.com/fixture/{file}.geojson"),
    attribution = Basemap.Text("Natural Earth (public domain)"),
    maximum = Some(PmTiles.Zoom(8)),
    bbox = Basemap.Status.Bbox("-25,-15,25,15"),
    acquisition = BasemapService.Acquisition.PhysicalNames(
      BasemapService.Names(
        files = Vector(BasemapService.Names.File("synthetic")),
        features = BasemapService.Names.Features(16),
        tiles = BasemapService.Names.Tiles(1024),
        bytes = BasemapService.Names.Bytes(1048576L),
        estimate = BasemapService.Names.Bytes(700L)
      )
    )
  )

  private def generated(): (Basemap.LayerFetch, Vector[Byte]) =
    val http = Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.ofVector(synthetic))))
    val grants = Grants(
      hosts = Vector(Url.Host("raw.githubusercontent.com")),
      roots = Vector.empty,
      tools = Vector.empty,
      extensions = Vector.empty
    )
    val fetch = HttpBasemapFetch(
      http,
      grants,
      Response.Largest(65536L),
      Clock.fixed(fetchedAt, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val store = StorageBasemapStore.inMemory
    val written = obtained(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    (written, obtained(store.read(Basemap.Layer.Labels)).getOrElse(fail("no archive")))

  private def expected: Map[ArchiveTiles.Address, Vector[Byte]] =
    val region = obtained(PmTilesExtract.bounds(source.bbox))
    val labels = obtained(
      NaturalEarth.parse(
        Basemap.Text("synthetic"),
        readFromString[Json](Content.ofVector(synthetic).text),
        NaturalEarth.FeatureLimit(16)
      )
    ).filter(NaturalEarth.within(_, region))
    val limits =
      NaturalEarthTiles.Limits(NaturalEarthTiles.Limits.Tiles(1024), NaturalEarthTiles.Limits.Bytes(1048576L))
    obtained(NaturalEarthTiles.generate(labels, PmTiles.Zoom(8), limits, Basemap.Cancellation.never))
      .map(tile => ArchiveTiles.Address.of(tile.id) -> ArchiveTiles.decoded(tile.bytes))
      .toMap

  test("the fetched labels archive serves exactly the tiles generated from the parsed labels inside the region"):
    val (written, archive) = generated()
    val read = obtained(ArchiveTiles.read(archive))
    val wanted = expected
    assert(wanted.size > 1, wanted.keySet)
    assertEquals(read.tiles.keySet, wanted.keySet)
    assertEquals(read.tiles.view.mapValues(ArchiveTiles.decoded).toMap, wanted)
    assertEquals(read.header.tileType, PmTiles.TileType.Mvt)
    assertEquals(read.maxZoom, 8)
    assertEquals(read.header.addressedTiles, PmTiles.Header.AddressedTiles.lifted(wanted.size.toLong))
    assertEquals(written.sha256, Some(BasemapService.sha256(archive)))

  test("the archive records its source, region, fetch time and credit"):
    val (_, archive) = generated()
    val read = obtained(ArchiveTiles.read(archive))
    assertEquals(read.attribution, Some("Natural Earth (public domain)"))
    assertEquals(read.own("source"), Some("https://raw.githubusercontent.com/fixture/{file}.geojson"))
    assertEquals(read.own("bbox"), Some("-25.0,-15.0,25.0,15.0"))
    assertEquals(read.own("fetchedAt").map(Instant.parse), Some(fetchedAt))
    val (west, south, east, north) = read.bounds
    assert(west <= -25.0 && south <= -15.0 && east >= 25.0 && north >= 15.0, read.bounds)

  test("generation is deterministic: the same input and clock write the same archive"):
    assertEquals(generated()._2, generated()._2)
