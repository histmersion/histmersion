package com.histmersion
package util.basemap

import util.http.{Header, Http, Request, Response, Status, Url}
import util.storage.{Content, Key}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class RangeExtractSuite extends FunSuite:
  private def modes: Vector[String] = Vector("vector-trim", "vector-keep-all", "vector-numeric", "terrain", "focus")

  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/range-extract/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def input(mode: String): Vector[Byte] =
    resource(if mode.startsWith("vector-") then "vector-input.pmtiles" else "terrain-input.pmtiles")

  private def source(mode: String): BasemapService.LayerSource =
    val vector = mode.startsWith("vector-")
    val focus = mode == "focus"
    BasemapService.LayerSource(
      layer = if vector then Basemap.Layer.Vector else Basemap.Layer.Terrain,
      url = if vector then Url("https://pmtiles.test/{build}") else Url("https://pmtiles.test/terrain.pmtiles"),
      attribution = Basemap.Text("fixture credit"),
      listing = Option.when(vector)(
        BasemapService.Listing(Url("https://pmtiles.test/builds.json"), Basemap.Text("fixture.pmtiles"))
      ),
      maximum = Some(PmTiles.Zoom(5)),
      bbox = if focus then Basemap.Status.Bbox("0,0,90,90")
      else if mode == "vector-numeric" then Basemap.Status.Bbox("-180,-90,180,90")
      else Basemap.Status.Bbox("world"),
      minimum = Option.when(focus)(PmTiles.Zoom(2)),
      destination = Option.when(focus)(Key("terrain-focus/extract.pmtiles")),
      keepAll = if mode == "vector-keep-all" then Basemap.KeepAll.KeepAll else Basemap.KeepAll.Trim,
      drop = Option.when(vector)(Basemap.VectorDrop("physical"))
    )

  private def extracted(mode: String): (Vector[Byte], Vector[Request]) =
    val upstream = input(mode)
    val requests = AtomicReference(Vector.empty[Request])
    val http = Http.scripted { request =>
      val _ = requests.updateAndGet(_ :+ request)
      if request.url == Url("https://pmtiles.test/builds.json") then
        Right(Response(Status(200), Vector.empty, Content.utf8("""[{"key":"fixture.pmtiles"}]""")))
      else
        val answer = BasemapServiceContract.rangeResponse(request, upstream)
        Right(
          Response(
            answer.status,
            answer.headers.filterNot(_.name == Header.Name("ETag")) :+
              Header(Header.Name("ETag"), Header.Value("fixture-archive")),
            answer.body
          )
        )
    }
    val chosen = source(mode)
    val store = StorageBasemapStore.inMemory
    val target: BasemapStore^ = chosen.destination match
      case None      => store
      case Some(key) => store.at(key)
    val fetch = HttpBasemapFetch(
      http,
      BasemapServiceContract.grants,
      Response.Largest(1048576L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val written = obtained(fetch.transfer(chosen, target, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val archive: Vector[Byte] = obtained(target.read(chosen.layer)).getOrElse(fail("no extract"))
    assertEquals(written.sha256, Some(BasemapService.sha256(archive)))
    val key = chosen.destination.getOrElse(store.keyOf(chosen.layer))
    assertEquals(obtained(store.list), Vector(if chosen.destination.isDefined then Key("terrain-focus") else key))
    (archive, requests.get())

  private def wanted(mode: String, address: ArchiveTiles.Address): Boolean =
    if mode != "focus" then true
    else
      val tiles = 1L << address.zoom
      address.zoom >= 2 && address.column >= tiles / 2 && address.row < tiles / 2

  private def entries(archive: Vector[Byte]): (PmTiles.Header, Vector[PmTiles.Entry]) =
    val header = obtained(PmTiles.parseHeader(archive.take(127)))
    val root = obtained(PmTiles.slice(archive, header.rootOffset, header.rootLength))
    (header, obtained(PmTiles.decompress(root, header.internalCompression).flatMap(PmTiles.decodeDirectory)))

  modes.foreach { mode =>
    test(s"$mode: the extract serves exactly the input's tiles inside its window, with the layers it keeps"):
      val (archive, _) = extracted(mode)
      val source = obtained(ArchiveTiles.read(input(mode)))
      val read = obtained(ArchiveTiles.read(archive))
      val window = source.tiles.keySet.filter(wanted(mode, _))
      assert(window.nonEmpty, mode)
      def kept(address: ArchiveTiles.Address): Vector[Byte] =
        val original = source.tiles(address)
        if mode == "vector-trim" || mode == "vector-numeric" then
          ArchiveTiles.decoded(
            obtained(VectorTiles.drop(original, source.header.tileCompression, Basemap.VectorDrop("physical")))
          )
        else ArchiveTiles.decoded(original)
      val expected = window.filter(kept(_).nonEmpty)
      assertEquals(read.tiles.keySet, expected, mode)
      read.tiles.keySet.foreach(address =>
        assertEquals(ArchiveTiles.decoded(read.tiles(address)), kept(address), s"$mode ${address.toString}")
      )
      assertEquals(read.header.tileType, source.header.tileType, mode)
      assertEquals(read.attribution, Some("fixture credit"), mode)
      assert(read.maxZoom <= 5 && read.maxZoom >= source.maxZoom.min(5), read.header)
      if mode == "focus" then assert(read.minZoom >= 2, read.header)
      if mode.startsWith("vector-") then
        val keepAll = mode == "vector-keep-all"
        assertEquals(read.ownFlag("keepAll"), Some(keepAll), mode)
        assertEquals(read.own("drop"), Some(if keepAll then "" else "physical"), mode)
  }

  test("numeric world bounds extract the same tiles as the world"):
    val world = obtained(ArchiveTiles.read(extracted("vector-trim")._1))
    val numeric = obtained(ArchiveTiles.read(extracted("vector-numeric")._1))
    assertEquals(numeric.tiles, world.tiles)
    assertEquals(numeric.header.tileType, world.header.tileType)

  test("tile data comes in one coalesced range across the payload gap, covering every needed content once"):
    modes.foreach { mode =>
      val (_, requests) = extracted(mode)
      val (header, listed) = entries(input(mode))
      val data = PmTiles.ByteOffset.rawOf(header.dataOffset)
      val needed = listed.filter(entry => wanted(mode, ArchiveTiles.Address.of(entry.tileId)))
      val start = data + needed.map(entry => PmTiles.ByteOffset.rawOf(entry.offset)).min
      val end = data + needed
        .map(entry => PmTiles.ByteOffset.rawOf(entry.offset) + PmTiles.Entry.Length.rawOf(entry.length).toLong)
        .max - 1L
      val ranges = requests
        .flatMap(_.headers.find(_.name == Header.Name("Range")))
        .map(header => Basemap.Text.rawOf(Basemap.Text.lift.carried(header.value)))
        .filter(_.stripPrefix("bytes=").takeWhile(_ != '-').toLongOption.exists(_ >= data))
      assertEquals(ranges, Vector(s"bytes=$start-$end"), mode)
    }
