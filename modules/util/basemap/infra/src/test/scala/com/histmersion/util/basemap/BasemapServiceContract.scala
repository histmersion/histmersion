package com.histmersion
package util.basemap

import util.http.{Header, Http, Request, Response, Status, Url}
import util.plugins.Grants
import util.storage.{Content, Key}

import munit.FunSuite

abstract class BasemapServiceContract extends FunSuite:
  private def present[A](answer: Option[A]): A = answer match
    case Some(found) => found
    case None        => fail("expected a value")

  private def obtained[E, A](answer: Either[E, A]): A = answer match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  protected def withService[A](use: (BasemapService, BasemapStore) => A): A

  protected val vectorUrl: Url = Url("https://pmtiles.test/vector.pmtiles")

  protected def site: BasemapService.Site = BasemapServiceContract.site

  protected def archive: Vector[Byte] = BasemapServiceContract.archive

  private def assertWholeExtract(written: Option[Vector[Byte]]): Unit =
    val extract = obtained(ArchiveTiles.read(present(written)))
    assertEquals(
      extract.tiles,
      Map(
        ArchiveTiles.Address(zoom = 0, column = 0L, row = 0L) -> Vector[Byte](1, 2, 3, 4),
        ArchiveTiles.Address(zoom = 1, column = 1L, row = 0L) -> Vector[Byte](5, 6, 7)
      )
    )
    assertEquals(extract.header.tileType, PmTiles.TileType.Mvt)
    assertEquals((extract.minZoom, extract.maxZoom), (0, 1))
    assertEquals(extract.attribution, Some("test attribution"))

  test("staged grid ranges read only their named bytes and refuse missing or incomplete rows"):
    withService { (_, store) =>
      val key = Key(".bathymetry.part/grid/rows")
      assertEquals(store.at(key).write(Basemap.Layer.Bathymetry, Vector[Byte](10, 20, 30, 40)), Right(()))
      assertEquals(store.range(key, PmTiles.ByteOffset(1L), PmTiles.ByteCount(2L)), Right(Vector[Byte](20, 30)))
      assertEquals(store.range(key, PmTiles.ByteOffset(4L), PmTiles.ByteCount(0L)), Right(Vector.empty))
      assert(store.range(key, PmTiles.ByteOffset(3L), PmTiles.ByteCount(2L)).isLeft)
      assert(store.range(key, PmTiles.ByteOffset(-1L), PmTiles.ByteCount(1L)).isLeft)
      assert(store.range(key, PmTiles.ByteOffset(0L), PmTiles.ByteCount(-1L)).isLeft)
      assert(store.range(Key("absent"), PmTiles.ByteOffset(0L), PmTiles.ByteCount(1L)).isLeft)
      assertEquals(store.read(Basemap.Layer.Bathymetry), Right(None))
    }

  test("an empty store answers an unavailable status with every layer absent"):
    withService { (service, store) =>
      val status = service.status(running = None)
      assert(status.isRight, status)
      val found = obtained(status)
      assertEquals(found.available, Basemap.Status.Available.Unavailable)
      assertEquals(found.layers.size, 4)
      assert(found.layers.forall(_.present == Basemap.LayerInfo.Present.Absent))
      assertEquals(Basemap.Status.Dir.rawOf(found.dir), "Basemap")
      assertEquals(Basemap.Status.MapMaxZoom.rawOf(found.mapMaxZoom), 16)
      assertEquals(found.styles.map(_.id), Vector(Basemap.StyleState.Id("readable"), Basemap.StyleState.Id("physical")))
      assert(found.styles.forall(_.missing.isEmpty))
      assertEquals(found.hints, Vector.empty)
      assertEquals(found.regions, site.focusRegions.map((name, bbox) => Basemap.Region(name, bbox)))
      obtained(store.usable) match
        case None    => assertEquals(found.freeBytes, Basemap.Status.FreeBytes(0L))
        case Some(_) => assert(Basemap.Status.FreeBytes.rawOf(found.freeBytes) >= 0L)
    }

  test("a written layer shows present with its header's fields and a version"):
    withService { (service, store) =>
      val written = store.write(Basemap.Layer.Vector, archive)
      assertEquals(written, Right(()))
      val status = obtained(service.status(running = None))
      val vector = present(status.layers.find(_.layer == Basemap.Layer.Vector.wire))
      assertEquals(vector.present, Basemap.LayerInfo.Present.Present)
      assertEquals(Basemap.LayerInfo.Bytes.rawOf(vector.bytes), archive.length.toLong)
      assertEquals(vector.minZoom, Some(PmTiles.Zoom.lifted(0)))
      assertEquals(vector.maxZoom, Some(PmTiles.Zoom.lifted(1)))
      assertEquals(Basemap.LayerInfo.Tiles.rawOf(present(vector.tiles)), 2L)
      assertEquals(Basemap.LayerInfo.TileType.rawOf(present(vector.tileType)), "application/vnd.mapbox-vector-tile")
      assert(Basemap.LayerInfo.Version.rawOf(present(vector.version)).nonEmpty)
      assertEquals(
        service.status(running = None).map(_.layers.flatMap(_.version)),
        Right(status.layers.flatMap(_.version))
      )

      assertEquals(status.available, Basemap.Status.Available.Available)
    }

  test("a corrupt layer file shows present with the parse error"):
    withService { (service, store) =>
      val _ = store.write(Basemap.Layer.Vector, Vector[Byte](1, 2, 3))
      val status = obtained(service.status(running = None))
      val vector = present(status.layers.find(_.layer == Basemap.Layer.Vector.wire))
      assertEquals(vector.present, Basemap.LayerInfo.Present.Present)
      assert(vector.error.isDefined)
    }

  test("tile serves a stored tile, answers empty for a missing one, and refuses unknown layers"):
    withService { (service, store) =>
      val _ = store.write(Basemap.Layer.Vector, archive)
      val found = service.tile(
        Basemap.Layer.Vector.wire,
        PmTiles.Zoom.lifted(0),
        PmTiles.TileColumn.lifted(0L),
        PmTiles.TileRow.lifted(0L)
      )
      assertEquals(
        found.map {
          case Basemap.TileAnswer.Found(bytes, mime, _) => (bytes, PmTiles.TileType.Mime.rawOf(mime))
          case Basemap.TileAnswer.Empty(mime)           => (Vector.empty[Byte], PmTiles.TileType.Mime.rawOf(mime))
        },
        Right((Vector[Byte](1, 2, 3, 4), "application/vnd.mapbox-vector-tile"))
      )
      val missing = service.tile(
        Basemap.Layer.Vector.wire,
        PmTiles.Zoom.lifted(1),
        PmTiles.TileColumn.lifted(0L),
        PmTiles.TileRow.lifted(0L)
      )
      assertEquals(
        missing.map {
          case Basemap.TileAnswer.Empty(mime)        => PmTiles.TileType.Mime.rawOf(mime)
          case Basemap.TileAnswer.Found(bytes, _, _) => s"unexpected ${bytes.size}"
        },
        Right("application/vnd.mapbox-vector-tile")
      )
      val unknown = service.tile(
        Basemap.Layer.Wire.lifted("nope"),
        PmTiles.Zoom.lifted(0),
        PmTiles.TileColumn.lifted(0L),
        PmTiles.TileRow.lifted(0L)
      )
      assert(
        unknown.left.toOption.exists(_.head match
          case Basemap.Problem.UnknownLayer(_, _) => true
          case _                                  => false),
        unknown
      )
      val undownloaded = service.tile(
        Basemap.Layer.Terrain.wire,
        PmTiles.Zoom.lifted(0),
        PmTiles.TileColumn.lifted(0L),
        PmTiles.TileRow.lifted(0L)
      )
      assert(
        undownloaded.left.toOption.exists(_.head match
          case Basemap.Problem.Undownloaded(_, _) => true
          case _                                  => false),
        undownloaded
      )
    }

  test("remove deletes a layer's file and answers the removed names and bytes"):
    withService { (service, store) =>
      val _ = store.write(Basemap.Layer.Vector, archive)
      val removed = service.remove(Basemap.RemoveQuery(Basemap.Layer.Wires.lifted("vector")))
      assert(removed.isRight, removed)
      val found = obtained(removed)
      assertEquals(found.removed.map(Basemap.Removed.Value.rawOf), Vector("Basemap/vector.pmtiles"))
      assertEquals(Basemap.Removed.Bytes.rawOf(found.bytes), archive.length.toLong)
      assertEquals(store.read(Basemap.Layer.Vector), Right(None))
      val unknown = service.remove(Basemap.RemoveQuery(Basemap.Layer.Wires.lifted("nope")))
      assert(
        unknown.left.toOption.exists(_.head match
          case Basemap.Problem.UnknownLayer(_, _) => true
          case _                                  => false),
        unknown
      )
    }

  test("fetch through the host policy writes the layer, and a dry run writes nothing"):
    withService { (service, store) =>
      val dry = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.DryRun)
      assert(dry.isRight, dry)
      assertEquals(Basemap.LayerFetch.Written.rawOf(obtained(dry).written), false)
      assertEquals(store.read(Basemap.Layer.Vector), Right(None))
      val fetched = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply)
      assert(fetched.isRight, fetched)
      assertEquals(Basemap.LayerFetch.Written.rawOf(obtained(fetched).written), true)
      assertWholeExtract(obtained(store.read(Basemap.Layer.Vector)))
      val status = obtained(service.status(running = None))
      assertEquals(status.available, Basemap.Status.Available.Available)
    }

  test("a fetch of a layer with no configured source is refused"):
    withService { (service, _) =>
      val missing = service.fetchLayer(Basemap.Layer.Terrain, Basemap.DryRun.Apply)
      assert(
        missing.left.toOption.exists(_.head match
          case Basemap.Problem.MissingSource(_) => true
          case _                                => false),
        missing
      )
    }

object BasemapServiceContract:
  def sampler: TerrainSampler = RasterTerrainSampler(
    TerrainSampler.Limits(
      bytes = TerrainSampler.Bytes(1048576L),
      pixels = TerrainSampler.Pixels(1048576),
      decoded = TerrainSampler.Decoded(8),
      rendered = TerrainSampler.Rendered(96),
      maximumDepth = TerrainSampler.Depth(6)
    )
  )

  def site: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir.lifted("Basemap"),
    bbox = Basemap.Status.Bbox.lifted("world"),
    fetchCommand = Basemap.Status.FetchCommand.lifted("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom.lifted(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds.lifted(86400),
    language = Basemap.Language("en"),
    sources = Vector(
      BasemapService.LayerSource(
        layer = Basemap.Layer.Vector,
        url = Url("https://pmtiles.test/vector.pmtiles"),
        attribution = Basemap.Text.lifted("test attribution")
      )
    )
  )

  def rangeResponse(request: Request, bytes: Vector[Byte]): Response =
    val range = request.headers
      .find(_.name == Header.Name("Range"))
      .map(header => Basemap.Text.rawOf(Basemap.Text.lift.carried(header.value)))
    range.flatMap(_.stripPrefix("bytes=").split('-').toVector match
      case Vector(start, end) => for low <- start.toIntOption; high <- end.toIntOption yield (low, high)
      case _                  => None) match
      case Some((start, end)) =>
        Response(
          Status(206),
          Vector(
            Header(
              Header.Name("Content-Range"),
              Header.Value.lift
                .carried(Basemap.Text.lifted(s"bytes ${start.toString}-${end.toString}/${bytes.length.toString}"))
            ),
            Header(Header.Name("ETag"), Header.Value("\"recorded\""))
          ),
          Content.ofVector(bytes.slice(start, end + 1))
        )
      case None => Response(Status(200), Vector.empty, Content.ofVector(bytes))

  def recordedFetch(granted: Boolean): Http =
    Http.scripted { (request: Request) =>
      val host = request.url.host
      val grantedHost = host.exists(_.within(Url.Host("pmtiles.test")) == Url.Coverage.Within)
      if granted && grantedHost then
        Right(
          rangeResponse(request, archive)
        )
      else
        Right(
          Response(
            Status(404),
            Vector.empty,
            Content.ofVector(Vector.empty)
          )
        )
    }

  def grants: Grants =
    Grants(
      hosts = Vector(Url.Host("pmtiles.test")),
      roots = Vector.empty,
      tools = Vector.empty,
      extensions = Vector.empty
    )

  def archive: Vector[Byte] =
    val tile00 = Vector[Byte](1, 2, 3, 4)
    val tile10 = Vector[Byte](5, 6, 7)
    val data = tile00 ++ tile10
    val entries = Vector(
      PmTiles.Entry(
        tileId = PmTiles.tileId(PmTiles.Zoom.lifted(0), PmTiles.TileColumn.lifted(0L), PmTiles.TileRow.lifted(0L)),
        offset = PmTiles.ByteOffset.lifted(0L),
        length = PmTiles.Entry.Length.lifted(tile00.length),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      ),
      PmTiles.Entry(
        tileId = PmTiles.tileId(PmTiles.Zoom.lifted(1), PmTiles.TileColumn.lifted(1L), PmTiles.TileRow.lifted(0L)),
        offset = PmTiles.ByteOffset.lifted(tile00.length.toLong),
        length = PmTiles.Entry.Length.lifted(tile10.length),
        runLength = PmTiles.Entry.RunLength.lifted(1)
      )
    )
    val root = PmTiles.gzip(PmTiles.encodeDirectory(entries))
    val header = PmTiles.Header(
      rootOffset = PmTiles.ByteOffset.lifted(127L),
      rootLength = PmTiles.ByteCount.lifted(root.length.toLong),
      metadataOffset = PmTiles.ByteOffset.lifted(0L),
      metadataLength = PmTiles.ByteCount.lifted(0L),
      leafOffset = PmTiles.ByteOffset.lifted(0L),
      leafLength = PmTiles.ByteCount.lifted(0L),
      dataOffset = PmTiles.ByteOffset.lifted((127L + root.length).toLong),
      dataLength = PmTiles.ByteCount.lifted(data.length.toLong),
      addressedTiles = PmTiles.Header.AddressedTiles.lifted(2L),
      tileEntries = PmTiles.Header.TileEntries.lifted(2L),
      tileContents = PmTiles.Header.TileContents.lifted(2L),
      clustered = PmTiles.Header.Clustered.Unclustered,
      internalCompression = PmTiles.Compression.Gzip,
      tileCompression = PmTiles.Compression.Gzip,
      tileType = PmTiles.TileType.Mvt,
      minZoom = PmTiles.Zoom.lifted(0),
      maxZoom = PmTiles.Zoom.lifted(1),
      minLon = PmTiles.Header.E7.lifted(-180.0),
      minLat = PmTiles.Header.E7.lifted(-85.0),
      maxLon = PmTiles.Header.E7.lifted(180.0),
      maxLat = PmTiles.Header.E7.lifted(85.0),
      centerZoom = PmTiles.Zoom.lifted(0),
      centerLon = PmTiles.Header.E7.lifted(0.0),
      centerLat = PmTiles.Header.E7.lifted(0.0)
    )
    PmTiles.encodeHeader(header) ++ root ++ data
