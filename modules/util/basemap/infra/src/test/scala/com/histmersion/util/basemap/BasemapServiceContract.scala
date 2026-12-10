package com.histmersion.util.basemap

import com.histmersion.util.http.{Http, Request, Response, Status, Url}
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.Content
import munit.FunSuite

abstract class BasemapServiceContract extends FunSuite:
  protected def withService[A](use: (BasemapService, BasemapStore) => A): A

  protected val vectorUrl: Url = Url("https://pmtiles.test/vector.pmtiles")

  protected def site: BasemapService.Site = BasemapServiceContract.site

  protected def archive: Vector[Byte] = BasemapServiceContract.archive

  test("an empty store answers an unavailable status with every layer absent"):
    withService { (service, _) =>
      val status = service.status(running = None)
      assert(status.isRight, status)
      val found = status.toOption.get
      assertEquals(found.available, Basemap.Status.Available.Unavailable)
      assertEquals(found.layers.size, 4)
      assert(found.layers.forall(_.present == Basemap.LayerInfo.Present.Absent))
      assertEquals(Basemap.Status.Dir.rawOf(found.dir), "Basemap")
      assertEquals(Basemap.Status.MapMaxZoom.rawOf(found.mapMaxZoom), 16)
    }

  test("a written layer shows present with its header's fields and a version"):
    withService { (service, store) =>
      val written = store.write(Basemap.Layer.Vector, archive)
      assertEquals(written, Right(()))
      val status = service.status(running = None).toOption.get
      val vector = status.layers.find(_.layer == Basemap.Layer.Vector.wire).get
      assertEquals(vector.present, Basemap.LayerInfo.Present.Present)
      assertEquals(Basemap.LayerInfo.Bytes.rawOf(vector.bytes), archive.length.toLong)
      assertEquals(vector.minZoom, Some(PmTiles.Zoom.lifted(0)))
      assertEquals(vector.maxZoom, Some(PmTiles.Zoom.lifted(1)))
      assertEquals(Basemap.LayerInfo.Tiles.rawOf(vector.tiles.get), 2L)
      assertEquals(Basemap.LayerInfo.TileType.rawOf(vector.tileType.get), "application/vnd.mapbox-vector-tile")
      assertEquals(
        Basemap.LayerInfo.Version.rawOf(vector.version.get),
        Basemap.Text.rawOf(BasemapService.sha256(archive))
      )
      assertEquals(status.available, Basemap.Status.Available.Available)
    }

  test("a corrupt layer file shows present with the parse error"):
    withService { (service, store) =>
      val _ = store.write(Basemap.Layer.Vector, Vector[Byte](1, 2, 3))
      val status = service.status(running = None).toOption.get
      val vector = status.layers.find(_.layer == Basemap.Layer.Vector.wire).get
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
        unknown.left.toOption.get.head match { case Basemap.Problem.UnknownLayer(_, _) => true; case _ => false },
        unknown
      )
      val undownloaded = service.tile(
        Basemap.Layer.Terrain.wire,
        PmTiles.Zoom.lifted(0),
        PmTiles.TileColumn.lifted(0L),
        PmTiles.TileRow.lifted(0L)
      )
      assert(
        undownloaded.left.toOption.get.head match { case Basemap.Problem.Undownloaded(_, _) => true; case _ => false },
        undownloaded
      )
    }

  test("remove deletes a layer's file and answers the removed names and bytes"):
    withService { (service, store) =>
      val _ = store.write(Basemap.Layer.Vector, archive)
      val removed = service.remove(Basemap.RemoveQuery(Basemap.Layer.Wires.lifted("vector")))
      assert(removed.isRight, removed)
      val found = removed.toOption.get
      assertEquals(found.removed.map(Basemap.Removed.Value.rawOf), Vector("Basemap/vector.pmtiles"))
      assertEquals(Basemap.Removed.Bytes.rawOf(found.bytes), archive.length.toLong)
      assertEquals(store.read(Basemap.Layer.Vector), Right(None))
      val unknown = service.remove(Basemap.RemoveQuery(Basemap.Layer.Wires.lifted("nope")))
      assert(
        unknown.left.toOption.get.head match { case Basemap.Problem.UnknownLayer(_, _) => true; case _ => false },
        unknown
      )
    }

  test("fetch through the host policy writes the layer, and a dry run writes nothing"):
    withService { (service, store) =>
      val dry = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.DryRun)
      assert(dry.isRight, dry)
      assertEquals(Basemap.LayerFetch.Written.rawOf(dry.toOption.get.written), false)
      assertEquals(store.read(Basemap.Layer.Vector), Right(None))
      val fetched = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply)
      assert(fetched.isRight, fetched)
      assertEquals(Basemap.LayerFetch.Written.rawOf(fetched.toOption.get.written), true)
      assertEquals(store.read(Basemap.Layer.Vector), Right(Some(archive)))
      val status = service.status(running = None).toOption.get
      assertEquals(status.available, Basemap.Status.Available.Available)
    }

  test("a fetch of a layer with no configured source is refused"):
    withService { (service, _) =>
      val missing = service.fetchLayer(Basemap.Layer.Terrain, Basemap.DryRun.Apply)
      assert(
        missing.left.toOption.get.head match { case Basemap.Problem.MissingSource(_) => true; case _ => false },
        missing
      )
    }

object BasemapServiceContract:
  def site: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir.lifted("Basemap"),
    bbox = Basemap.Status.Bbox.lifted("world"),
    fetchCommand = Basemap.Status.FetchCommand.lifted("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom.lifted(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds.lifted(86400),
    sources = Vector(
      BasemapService.LayerSource(
        layer = Basemap.Layer.Vector,
        url = Url("https://pmtiles.test/vector.pmtiles"),
        attribution = Basemap.Text.lifted("test attribution")
      )
    )
  )

  def recordedFetch(granted: Boolean): Http =
    Http.scripted { (request: Request) =>
      val host = request.url.host
      val grantedHost = host.exists(_.within(Url.Host("pmtiles.test")) == Url.Coverage.Within)
      if granted && grantedHost then
        Right(
          Response(
            Status(200),
            Vector.empty,
            Content.ofVector(archive)
          )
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
