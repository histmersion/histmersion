package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.util.http.{Http, Request, Response, Status, Url}
import com.histmersion.util.storage.Content
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class SeaFloorOracleSuite extends FunSuite:
  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/seafloor/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def replay(gebco: Boolean): Unit =
    val reference = resource(if gebco then "gebco.pmtiles" else "etopo1.pmtiles")
    val header = obtained(PmTiles.parseHeader(reference.take(127)))
    val metadata = obtained(PmTiles.slice(reference, header.metadataOffset, header.metadataLength))
    val document =
      readFromString[Json](Content.ofVector(obtained(PmTiles.decompress(metadata, header.internalCompression))).text)
    val root = document.asObject.getOrElse(fail("master metadata object"))
    val mine = root("histmersion").flatMap(_.asObject).getOrElse(fail("master metadata"))
    def field(name: String): String = mine(name).flatMap(_.asString).getOrElse(fail(name))
    val download = BasemapService.Etopo(
      gap = BasemapService.Etopo.Gap(0L),
      tiles = BasemapService.Etopo.Tiles(16),
      estimate = BasemapService.Etopo.Bytes(81920L),
      minimumFree = BasemapService.Etopo.Bytes(0L)
    )
    val source = BasemapService.LayerSource(
      layer = Basemap.Layer.Bathymetry,
      url = Url("https://pmtiles.test/terrarium/{z}/{x}/{y}.png"),
      attribution = Basemap.Text.lifted(root("attribution").flatMap(_.asString).getOrElse(fail("attribution"))),
      maximum = Some(header.maxZoom),
      bbox = if gebco then Basemap.Status.Bbox.lifted(field("bbox")) else Basemap.Status.Bbox("world"),
      acquisition = if gebco then
        BasemapService.Acquisition.Gebco(
          BasemapService.Gebco(
            url = Url.lift.carried(Basemap.Text.lifted(field("source"))),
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
    val grid = obtained(PmTiles.gunzip(resource("grid.tif.gz"), PmTiles.ByteCount(1048576L)))
    val pngs = Vector("0-0-0.png", "1-0-0.png", "1-0-1.png", "1-1-1.png").map(name => name -> resource(name)).toMap
    def respond(request: Request): Response =
      val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(request.url))
      if url.endsWith(".tif") then BasemapServiceContract.rangeResponse(request, grid)
      else
        val name = url.stripPrefix("https://pmtiles.test/terrarium/").replace('/', '-')
        pngs.get(name).filter(_ => !gebco) match
          case Some(bytes) => Response(Status(200), Vector.empty, Content.ofVector(bytes))
          case None        => Response(Status(404), Vector.empty, Content.utf8("missing"))
    val fetch = HttpBasemapFetch(
      Http.scripted(request => Right(respond(request))),
      BasemapServiceContract.grants,
      Response.Largest(1048576L),
      Clock.fixed(Instant.parse(field("fetchedAt")), ZoneOffset.UTC),
      PmTiles.ByteCount(262144L)
    )
    val store = StorageBasemapStore.inMemory
    val written = obtained(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val generated: Vector[Byte] = obtained(store.read(source.layer)).getOrElse(fail("generated archive"))
    val difference = generated.zip(reference).indexWhere((actual, expected) => actual != expected)
    assertEquals(generated.size, reference.size, s"first differing byte: $difference")
    assertEquals(
      BasemapService.sha256(generated),
      BasemapService.sha256(reference),
      s"first differing byte: $difference"
    )
    assert(generated == reference)
    assertEquals(written.sha256, Some(BasemapService.sha256(reference)))
    val selected = source.modify(_.attribution).setTo(Basemap.Text("a different configured source"))
    val site = BasemapServiceContract.site.modify(_.sources).setTo(Vector(selected))
    val status = obtained(BasemapService(store, fetch, site, BasemapServiceContract.sampler).status(running = None))
    val bathymetry = status.layers.find(_.layer == Basemap.Layer.Bathymetry.wire).getOrElse(fail("bathymetry"))
    assertEquals(bathymetry.attribution, Basemap.LayerInfo.Attribution.lift.carried(source.attribution))

  test("ETOPO1 generation matches every archive byte from the pinned original service"):
    replay(gebco = false)

  test("GEBCO generation matches every archive byte from the pinned original service"):
    replay(gebco = true)
