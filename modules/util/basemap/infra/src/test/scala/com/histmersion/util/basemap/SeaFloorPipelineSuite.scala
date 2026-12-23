package com.histmersion
package util.basemap

import util.http.{Http, Request, Response, Status, Url}
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class SeaFloorPipelineSuite extends FunSuite:
  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/seafloor/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def at(name: String): ArchiveTiles.Address = name.split('-').toList match
    case zoom :: column :: row :: Nil =>
      ArchiveTiles.Address(zoom = zoom.toInt, column = column.toLong, row = row.toLong)
    case _ => fail(name)

  private def pngs: Map[ArchiveTiles.Address, Vector[Byte]] =
    Vector("0-0-0", "1-0-0", "1-0-1", "1-1-1").map(name => at(name) -> resource(name + ".png")).toMap

  private def download: BasemapService.Etopo = BasemapService.Etopo(
    gap = BasemapService.Etopo.Gap(0L),
    tiles = BasemapService.Etopo.Tiles(16),
    estimate = BasemapService.Etopo.Bytes(81920L),
    minimumFree = BasemapService.Etopo.Bytes(0L)
  )

  private def source(gebco: Boolean): BasemapService.LayerSource = BasemapService.LayerSource(
    layer = Basemap.Layer.Bathymetry,
    url = Url("https://pmtiles.test/terrarium/{z}/{x}/{y}.png"),
    attribution = Basemap.Text("ETOPO1 and GEBCO (fixture)"),
    maximum = Some(PmTiles.Zoom(1)),
    bbox = if gebco then Basemap.Status.Bbox("0,0,90,90") else Basemap.Status.Bbox("world"),
    acquisition = if gebco then
      BasemapService.Acquisition.Gebco(
        BasemapService.Gebco(
          url = Url("https://pmtiles.test/grid/n{north}s{south}w{west}e{east}.tif"),
          degrees = BasemapService.Gebco.Degrees(90),
          headers = PmTiles.ByteCount(262144L),
          rows = BasemapService.Gebco.Rows(16),
          grids = BasemapService.Gebco.Grids(8),
          pixels = BasemapService.Gebco.Pixels(65536),
          cacheBytes = BasemapService.Etopo.Bytes(1024L),
          download = download
        )
      )
    else BasemapService.Acquisition.Etopo(download)
  )

  private def generated(gebco: Boolean): (BasemapService.LayerSource, HttpBasemapFetch, BasemapStore, Vector[Byte]) =
    val grid = obtained(PmTiles.gunzip(resource("grid.tif.gz"), PmTiles.ByteCount(1048576L)))
    val answers = pngs
    def respond(request: Request): Response =
      val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(request.url))
      if url.endsWith(".tif") then BasemapServiceContract.rangeResponse(request, grid)
      else
        url.stripPrefix("https://pmtiles.test/terrarium/").split('/').toList match
          case zoom :: column :: row :: Nil if !gebco =>
            answers
              .get(at(s"$zoom-$column-${row.stripSuffix(".png")}"))
              .fold(Response(Status(404), Vector.empty, Content.utf8("missing")))(bytes =>
                Response(Status(200), Vector.empty, Content.ofVector(bytes))
              )
          case _ => Response(Status(404), Vector.empty, Content.utf8("missing"))
    val fetch = HttpBasemapFetch(
      Http.scripted(request => Right(respond(request))),
      BasemapServiceContract.grants,
      Response.Largest(1048576L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(262144L)
    )
    val chosen = source(gebco)
    val store = StorageBasemapStore.inMemory
    val written = obtained(fetch.transfer(chosen, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val archive: Vector[Byte] = obtained(store.read(chosen.layer)).getOrElse(fail("no archive"))
    assertEquals(written.sha256, Some(BasemapService.sha256(archive)))
    (chosen, fetch, store, archive)

  private def image(bytes: Vector[Byte]): (Int, Int) =
    val signature = Vector(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a).map(_.toByte)
    assertEquals(bytes.take(8), signature)
    assertEquals(Content.ofVector(bytes.slice(12, 16)).text, "IHDR")
    def number(from: Int): Int = bytes.slice(from, from + 4).foldLeft(0)((sum, byte) => (sum << 8) | (byte & 0xff))
    (number(16), number(20))

  test("ETOPO1: the world archive serves every answered template tile as sent and leaves the missing one out"):
    val (_, _, _, archive) = generated(gebco = false)
    val read = obtained(ArchiveTiles.read(archive))
    assertEquals(read.tiles, pngs)
    assertEquals(read.header.tileType, PmTiles.TileType.Png)
    assertEquals((read.minZoom, read.maxZoom), (0, 1))
    assertEquals(read.own("fetchedAt").map(Instant.parse), Some(Instant.EPOCH))
    assertEquals(read.attribution, Some("ETOPO1 and GEBCO (fixture)"))

  test("GEBCO: the region's archive holds one rendered PNG for each tile the region touches, and no other"):
    val (_, _, _, archive) = generated(gebco = true)
    val read = obtained(ArchiveTiles.read(archive))
    assertEquals(read.tiles.keySet, Set(at("0-0-0"), at("1-1-0"), at("1-1-1")))
    read.tiles.keySet.foreach(address => assertEquals(image(read.tiles(address)), (256, 256)))
    assertEquals(read.header.tileType, PmTiles.TileType.Png)
    assertEquals(read.own("bbox"), Some("0.0,0.0,90.0,90.0"))
    assertEquals(read.own("fetchedAt").map(Instant.parse), Some(Instant.EPOCH))
    val (west, south, east, north) = read.bounds
    assert(west <= 0.0 && south <= 0.0 && east >= 90.0 && north >= 85.0, read.bounds)

  test("the status credits the source the archive was fetched from, not a credit configured later"):
    Vector(false, true).foreach { gebco =>
      val (chosen, fetch, store, _) = generated(gebco)
      val selected = chosen.modify(_.attribution).setTo(Basemap.Text("a different configured source"))
      val site = BasemapServiceContract.site.modify(_.sources).setTo(Vector(selected))
      val status = obtained(BasemapService(store, fetch, site, BasemapServiceContract.sampler).status(running = None))
      val bathymetry = status.layers.find(_.layer == Basemap.Layer.Bathymetry.wire).getOrElse(fail("bathymetry"))
      assertEquals(bathymetry.attribution, Basemap.LayerInfo.Attribution.lift.carried(chosen.attribution))
    }

  test("generation is deterministic for both acquisitions"):
    Vector(false, true).foreach(gebco => assertEquals(generated(gebco)._4, generated(gebco)._4, gebco.toString))
