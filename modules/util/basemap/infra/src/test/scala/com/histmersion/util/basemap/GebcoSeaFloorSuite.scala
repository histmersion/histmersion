package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.raster.{GeoTiff, Png, Raster, Terrarium}
import com.histmersion.util.http.{Header, Http, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.optics.syntax.*
import java.nio.{ByteBuffer, ByteOrder}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class GebcoSeaFloorSuite extends FunSuite:
  private def source: BasemapService.LayerSource = BasemapService.LayerSource(
    layer = Basemap.Layer.Bathymetry,
    url = Url("https://pmtiles.test/terrarium/{z}/{x}/{y}.png"),
    attribution = Basemap.Text("synthetic grid"),
    maximum = Some(PmTiles.Zoom(1)),
    bbox = Basemap.Status.Bbox("10,10,20,20")
  )

  private def settings: BasemapService.Gebco = BasemapService.Gebco(
    url = Url("https://pmtiles.test/grid/n{north}s{south}w{west}e{east}.tif"),
    degrees = BasemapService.Gebco.Degrees(90),
    headers = PmTiles.ByteCount(128L),
    rows = BasemapService.Gebco.Rows(16),
    grids = BasemapService.Gebco.Grids(8),
    pixels = BasemapService.Gebco.Pixels(65536),
    cacheBytes = BasemapService.Etopo.Bytes(1024L),
    download = BasemapService.Etopo(
      gap = BasemapService.Etopo.Gap(0L),
      tiles = BasemapService.Etopo.Tiles(16),
      estimate = BasemapService.Etopo.Bytes(81920L),
      minimumFree = BasemapService.Etopo.Bytes(0L)
    )
  )

  private def image: Vector[Byte] =
    val fields = Vector(
      (256, 4, 1, 2),
      (257, 4, 1, 2),
      (258, 3, 1, 16),
      (259, 3, 1, 1),
      (273, 4, 2, 208),
      (277, 3, 1, 1),
      (278, 4, 1, 1),
      (284, 3, 1, 1),
      (339, 3, 1, 2),
      (33550, 12, 3, 224),
      (33922, 12, 6, 248),
      (42113, 2, 7, 304)
    )
    val out = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
    val _ = out.put(73.toByte).put(73.toByte).putShort(42.toShort).putInt(8).putShort(fields.size.toShort)
    fields.foreach { (tag, kind, count, value) =>
      val _ = out.putShort(tag.toShort).putShort(kind.toShort).putInt(count).putInt(value)
    }
    val _ = out.putInt(0).position(208).putInt(4096).putInt(4100).position(224)
    val _ = out.putDouble(44.5).putDouble(45.0).putDouble(0.0).position(248)
    val _ = out.putDouble(0.0).putDouble(0.0).putDouble(0.0).putDouble(0.0).putDouble(90.0).putDouble(0.0)
    val _ = out.position(304)
    "-32768\u0000".foreach(character => out.put(character.toByte))
    out.array().toVector

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def metadataRemote: GebcoSeaFloor.Remote = new GebcoSeaFloor.Remote:
    def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
      val _ = url
      val first = PmTiles.ByteOffset.rawOf(offset).toInt
      Right(image.slice(first, first + PmTiles.ByteCount.rawOf(count).toInt))

  private def planned: GebcoSeaFloor.Plan =
    obtained(GebcoSeaFloor.plan(source, settings, PmTiles.ByteCount(2048L), metadataRemote, Basemap.Cancellation.never))

  private def renderPlan: GebcoSeaFloor.Plan = obtained(
    GebcoSeaFloor.plan(
      source.modify(_.bbox).setTo(Basemap.Status.Bbox("0,0,90,90")),
      settings,
      PmTiles.ByteCount(2048L),
      metadataRemote,
      Basemap.Cancellation.never
    )
  )

  private def acquired: BasemapService.LayerSource = source
    .modify(_.bbox)
    .setTo(Basemap.Status.Bbox("0,0,90,90"))
    .modify(_.acquisition)
    .setTo(BasemapService.Acquisition.Gebco(settings))

  private def remoteImage: Vector[Byte] =
    image ++ Vector.fill(4096 - image.size)(0.toByte) ++ Vector[Byte](1, 0, 0, -128, -7, -1, 9, 0)

  private def isGrid(request: Request): Boolean =
    Basemap.Text.rawOf(Basemap.Text.lift.carried(request.url)).endsWith(".tif")

  private def requestStart(request: Request): Long = request.headers
    .find(_.name == Header.Name("Range"))
    .map(header =>
      Basemap.Text.rawOf(Basemap.Text.lift.carried(header.value)).stripPrefix("bytes=").takeWhile(_ != '-')
    )
    .flatMap(_.toLongOption)
    .getOrElse(fail("no byte range"))

  private def provider(http: Http): HttpBasemapFetch = HttpBasemapFetch(
    http,
    BasemapServiceContract.grants,
    Response.Largest(2048L),
    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
    PmTiles.ByteCount(128L)
  )

  test("GEBCO dry runs read pinned metadata but never grid rows, fallback tiles or local files"):
    val calls = AtomicInteger(0)
    val http = Http.scripted { request =>
      assert(isGrid(request))
      assert(requestStart(request) < 4096L)
      if calls.getAndIncrement() > 0 then assert(request.headers.exists(_.name == Header.Name("If-Match")))
      Right(BasemapServiceContract.rangeResponse(request, remoteImage))
    }
    val store = StorageBasemapStore.inMemory
    val result = obtained(provider(http).transfer(acquired, store, Basemap.DryRun.DryRun, Basemap.Cancellation.never))
    assertEquals(result.bytes, Basemap.LayerFetch.Bytes(8L))
    assertEquals(result.written, Basemap.LayerFetch.Written.lifted(raw = false))
    assert(calls.get() > 1)
    assertEquals(store.list, Right(Vector.empty))

  test("HTTP acquisition pins the grid, generates staged PNGs and publishes one padded archive"):
    val bulk = AtomicInteger(0)
    val fallback = AtomicInteger(0)
    val http = Http.scripted { request =>
      if isGrid(request) then
        if requestStart(request) >= 4096L then
          val _ = bulk.incrementAndGet()
          assert(request.headers.exists(_.name == Header.Name("If-Match")))
        Right(BasemapServiceContract.rangeResponse(request, remoteImage))
      else
        val _ = fallback.incrementAndGet()
        assert(!request.headers.exists(_.name == Header.Name("Range")))
        Right(Response(Status(404), Vector.empty, Content.utf8("missing")))
    }
    val store = StorageBasemapStore.inMemory
    val result = obtained(provider(http).transfer(acquired, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val bytes: Vector[Byte] = obtained(store.read(source.layer)).getOrElse(fail("no generated archive"))
    val header = obtained(PmTiles.parseHeader(bytes.take(127)))
    assertEquals(header.dataOffset, PmTiles.ByteOffset(16384L))
    assertEquals(header.addressedTiles, PmTiles.Header.AddressedTiles(3L))
    assertEquals(header.tileType, PmTiles.TileType.Png)
    assertEquals(header.tileCompression, PmTiles.Compression.None)
    assertEquals(result.bytes, Basemap.LayerFetch.Bytes.lifted(bytes.size.toLong))
    assertEquals(result.sha256, Some(BasemapService.sha256(bytes)))
    assertEquals(bulk.get(), 1)
    assertEquals(fallback.get(), 3)
    val png = obtained(store.tile(source.layer, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))) match
      case Some(Basemap.TileAnswer.Found(bytes, _, _)) => bytes
      case other                                       => fail(other.toString)
    val tile = obtained(Png.decode(png, Raster.Budget(65536)))
    assertEquals(metres(tile, column = 16, row = 200), -7f)
    assertEquals(metres(tile, column = 63, row = 200), 1f)
    assertEquals(metres(tile, column = 200, row = 16), 0f)
    assertEquals(store.children(Key(".bathymetry.part")), Right(Vector.empty))

  test("a grid version change refuses the acquisition before replacing the old archive"):
    val http = Http.scripted { request =>
      assert(isGrid(request))
      val response = BasemapServiceContract.rangeResponse(request, remoteImage)
      if requestStart(request) == 0L then Right(response)
      else
        Right(
          response
            .modify(_.headers)
            .using(headers =>
              headers.filterNot(_.name == Header.Name("ETag")) :+ Header(Header.Name("ETag"), Header.Value("changed"))
            )
        )
    }
    val store = StorageBasemapStore.inMemory
    val previous = BasemapServiceContract.archive
    assertEquals(store.write(source.layer, previous), Right(()))
    assert(provider(http).transfer(acquired, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
    assertEquals(store.read(source.layer), Right(Some(previous)))
    assertEquals(store.children(Key(".bathymetry.part")), Right(Vector.empty))

  final private class LowSpace(store: BasemapStore^) extends BasemapStore:
    export store.{usable as _, *}
    def usable: Either[Problems, Option[BasemapStore.Bytes]] = Right(Some(BasemapStore.Bytes(1L)))

  test("space refusal happens after metadata planning and before any bulk request"):
    val http = Http.scripted { request =>
      assert(isGrid(request))
      assert(requestStart(request) < 4096L)
      Right(BasemapServiceContract.rangeResponse(request, remoteImage))
    }
    val store = StorageBasemapStore.inMemory
    val result =
      provider(http).transfer(acquired, new LowSpace(store), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(Basemap.Problem.Space(BasemapStore.Bytes(491528L), BasemapStore.Bytes(1L), BasemapStore.Bytes(0L)))
    )
    assertEquals(store.list, Right(Vector.empty))

  final private class Cancelling(store: BasemapStore^, cancelled: AtomicBoolean) extends BasemapStore:
    export store.{writeStreaming as _, *}
    def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit] =
      val stopping = new BasemapStore.Producer:
        def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] =
          val observing = new BasemapStore.Writer:
            def append(bytes: Vector[Byte]): Either[Problems, Unit] = writer.append(bytes).map(_ => cancelled.set(true))
          producer.produce(observing)
      store.writeStreaming(layer, stopping)

  test("cancellation during GEBCO publication preserves the old archive and reusable grid rows"):
    val http = Http.scripted { request =>
      if isGrid(request) then Right(BasemapServiceContract.rangeResponse(request, remoteImage))
      else Right(Response(Status(404), Vector.empty, Content.utf8("missing")))
    }
    val store = StorageBasemapStore.inMemory
    val previous = BasemapServiceContract.archive
    assertEquals(store.write(source.layer, previous), Right(()))
    val cancelled = AtomicBoolean(false)
    val cancellation = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State =
        if cancelled.get() then Basemap.Cancellation.State.Cancelled else Basemap.Cancellation.State.Active
    val result = provider(http).transfer(acquired, new Cancelling(store, cancelled), Basemap.DryRun.Apply, cancellation)
    assertEquals(result.left.toOption.map(_.head), Some(Basemap.Problem.Cancelled(source.layer.wire)))
    assertEquals(store.read(source.layer), Right(Some(previous)))
    assert(obtained(store.children(Key(".bathymetry.part"))).nonEmpty)

  private def seedRows(plan: GebcoSeaFloor.Plan, store: BasemapStore^, root: Key): Unit =
    plan.parts.foreach { part =>
      part.runs.foreach { run =>
        assertEquals(
          store
            .at(GebcoSeaFloor.runKey(root, part, run))
            .write(source.layer, Vector[Byte](1, 0, 0, -128, -7, -1, 9, 0)),
          Right(())
        )
      }
    }

  private def metres(image: Raster, column: Int, row: Int): Float =
    Terrarium.Elevation.metres(Terrarium.elevation(image.pixels(row * Raster.Width.int(image.width) + column)))

  test("tile rendering averages quarter samples and lazily fills missing edge pixels from ETOPO"):
    val plan = renderPlan
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/render")
    seedRows(plan, store, root)
    val alternate = obtained(
      Terrarium.render(Raster.Width(1), Raster.Height(1), Vector(Terrarium.Elevation.of(-100f)), Raster.Budget(4))
    )
    val png = Png.encode(alternate, Png.Compression(6))
    val calls = AtomicInteger(0)
    val fallback = new GebcoSeaFloor.Fallback:
      def tile(coordinate: SeaFloorTiles.Tile): Either[Problems, Option[Vector[Byte]]] =
        val _ = calls.incrementAndGet()
        assertEquals(coordinate, SeaFloorTiles.Tile(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)))
        Right(Some(png))
    val rows = GebcoSeaFloor.Rows(store, root, settings.cacheBytes)
    val result = obtained(
      GebcoSeaFloor.render(
        plan,
        rows,
        SeaFloorTiles.Tile(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
        Raster.Budget(65536),
        fallback,
        Basemap.Cancellation.never
      )
    )
    assertEquals((Raster.Width.int(result.width), Raster.Height.int(result.height)), (256, 256))
    assertEquals(metres(result, column = 16, row = 200), -7f)
    assertEquals(metres(result, column = 63, row = 200), 1f)
    assertEquals(metres(result, column = 80, row = 16), -100f)
    assertEquals(metres(result, column = 200, row = 16), -100f)
    assertEquals(calls.get(), 1)

  test("uncovered interior pixels remain sea level without a fallback request"):
    val plan =
      renderPlan.modify(_.region).setTo(obtained(PmTilesExtract.bounds(Basemap.Status.Bbox("-180,-90,180,90"))))
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/render")
    seedRows(plan, store, root)
    val fallback = new GebcoSeaFloor.Fallback:
      def tile(coordinate: SeaFloorTiles.Tile): Either[Problems, Option[Vector[Byte]]] =
        val _ = coordinate
        fail("an interior hole must stay at sea level")
    val rows = GebcoSeaFloor.Rows(store, root, settings.cacheBytes)
    val result = obtained(
      GebcoSeaFloor.render(
        plan,
        rows,
        SeaFloorTiles.Tile(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
        Raster.Budget(65536),
        fallback,
        Basemap.Cancellation.never
      )
    )
    assertEquals(metres(result, column = 16, row = 200), -7f)
    assertEquals(metres(result, column = 200, row = 16), 0f)
    assertEquals(metres(result, column = 80, row = 16), 0f)

  test("rendering refuses an exhausted pixel budget and cancellation before reading rows or fallback"):
    val plan = renderPlan
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/render")
    val rows = GebcoSeaFloor.Rows(store, root, settings.cacheBytes)
    val tile = SeaFloorTiles.Tile(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
    val fallback = new GebcoSeaFloor.Fallback:
      def tile(coordinate: SeaFloorTiles.Tile): Either[Problems, Option[Vector[Byte]]] =
        val _ = coordinate
        fail("a refused renderer must not ask for a fallback")
    assertEquals(
      GebcoSeaFloor
        .render(plan, rows, tile, Raster.Budget(1), fallback, Basemap.Cancellation.never)
        .left
        .toOption
        .map(_.head),
      Some(Raster.Problem.BudgetExceeded)
    )
    val cancelled = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State = Basemap.Cancellation.State.Cancelled
    assertEquals(
      GebcoSeaFloor.render(plan, rows, tile, Raster.Budget(65536), fallback, cancelled).left.toOption.map(_.head),
      Some(Basemap.Problem.Cancelled(source.layer.wire))
    )

  private def wholePart: GebcoSeaFloor.Part =
    val part = planned.parts.headOption.getOrElse(fail("no grid"))
    val window = part.grid
      .window(GeoTiff.Degrees(0.0), GeoTiff.Degrees(0.0), GeoTiff.Degrees(90.0), GeoTiff.Degrees(90.0))
      .getOrElse(fail("no full window"))
    part.modify(_.window).setTo(window).modify(_.runs).setTo(obtained(part.grid.runs(window, GeoTiff.Length(8))))

  final private class Counting(store: BasemapStore^, calls: AtomicInteger) extends BasemapStore:
    export store.{range as _, *}
    def range(key: Key, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
      val _ = calls.incrementAndGet()
      store.range(key, offset, count)

  test("the row cache bounds retained bytes, evicts old rows and excludes no-data samples"):
    val part = wholePart
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/rows")
    val run = part.runs.headOption.getOrElse(fail("no rows"))
    assertEquals(
      store.at(GebcoSeaFloor.runKey(root, part, run)).write(source.layer, Vector[Byte](1, 0, 0, -128, -7, -1, 9, 0)),
      Right(())
    )
    val calls = AtomicInteger(0)
    val cache = GebcoSeaFloor.Rows(new Counting(store, calls), root, BasemapService.Etopo.Bytes(4L))
    def sample(column: Int, row: Int): Option[Short] =
      obtained(cache.at(part, GeoTiff.Column.of(column), GeoTiff.Row.of(row))).map(GeoTiff.Elevation.short)
    assertEquals(sample(column = 0, row = 1), Some((-7).toShort))
    assertEquals(sample(column = 1, row = 1), Some(9.toShort))
    assertEquals(calls.get(), 1)
    assertEquals(sample(column = 1, row = 0), None)
    assertEquals(calls.get(), 2)
    assertEquals(sample(column = 0, row = 1), Some((-7).toShort))
    assertEquals(calls.get(), 3)
    assertEquals(cache.bytes, PmTiles.ByteCount(4L))
    assertEquals(sample(column = 2, row = 1), None)
    assertEquals(calls.get(), 3)

  test("rows exceeding the cache budget fail before I/O and incomplete files are never cached"):
    val part = wholePart
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/rows")
    val run = part.runs.headOption.getOrElse(fail("no rows"))
    val calls = AtomicInteger(0)
    val small = GebcoSeaFloor.Rows(new Counting(store, calls), root, BasemapService.Etopo.Bytes(3L))
    assert(small.at(part, GeoTiff.Column(0), GeoTiff.Row(0)).isLeft)
    assertEquals(calls.get(), 0)
    assertEquals(store.at(GebcoSeaFloor.runKey(root, part, run)).write(source.layer, Vector[Byte](1, 0, 2)), Right(()))
    val cache = GebcoSeaFloor.Rows(new Counting(store, calls), root, BasemapService.Etopo.Bytes(8L))
    assert(cache.at(part, GeoTiff.Column(0), GeoTiff.Row(0)).isLeft)
    assertEquals(cache.bytes, PmTiles.ByteCount(0L))
    assertEquals(calls.get(), 1)

  test("row downloads resume matching parts and replace an incomplete staged range"):
    val plan = planned
    val part = plan.parts.headOption.getOrElse(fail("no grid"))
    val run = part.runs.headOption.getOrElse(fail("no rows"))
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/synthetic")
    val key = GebcoSeaFloor.runKey(root, part, run)
    val calls = AtomicInteger(0)
    val remote = new GebcoSeaFloor.Remote:
      def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
        val _ = calls.incrementAndGet()
        assertEquals(url, part.url)
        assertEquals(offset, PmTiles.ByteOffset(4100L))
        assertEquals(count, PmTiles.ByteCount(4L))
        Right(Vector[Byte](1, 0, 2, 0))
    assertEquals(GebcoSeaFloor.download(plan, store, root, remote, Basemap.Cancellation.never), Right(()))
    assertEquals(GebcoSeaFloor.download(plan, store, root, remote, Basemap.Cancellation.never), Right(()))
    assertEquals(calls.get(), 1)
    assertEquals(store.range(key, PmTiles.ByteOffset(0L), PmTiles.ByteCount(4L)), Right(Vector[Byte](1, 0, 2, 0)))
    assertEquals(store.at(key).write(source.layer, Vector[Byte](1, 0)), Right(()))
    assertEquals(GebcoSeaFloor.download(plan, store, root, remote, Basemap.Cancellation.never), Right(()))
    assertEquals(calls.get(), 2)
    assertEquals(store.read(source.layer), Right(None))

  test("incomplete row responses and cancellation preserve completed parts and the current archive"):
    val plan = planned
    val part = plan.parts.headOption.getOrElse(fail("no grid"))
    val run = part.runs.headOption.getOrElse(fail("no rows"))
    val store = StorageBasemapStore.inMemory
    val root = Key(".bathymetry.part/synthetic")
    val key = GebcoSeaFloor.runKey(root, part, run)
    val previous = BasemapServiceContract.archive
    assertEquals(store.write(source.layer, previous), Right(()))
    assertEquals(store.at(key).write(source.layer, Vector[Byte](9, 0)), Right(()))
    val remote = new GebcoSeaFloor.Remote:
      def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
        val _ = (url, offset, count)
        Right(Vector[Byte](1))
    assert(GebcoSeaFloor.download(plan, store, root, remote, Basemap.Cancellation.never).isLeft)
    assertEquals(store.at(key).read(source.layer), Right(Some(Vector[Byte](9, 0))))
    val cancelled = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State = Basemap.Cancellation.State.Cancelled
    assert(GebcoSeaFloor.download(plan, store, root, remote, cancelled).isLeft)
    assertEquals(store.read(source.layer), Right(Some(previous)))

  test("planning reads the intersecting grid metadata and only schedules its intersecting rows"):
    val calls = AtomicInteger(0)
    val remote = new GebcoSeaFloor.Remote:
      def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
        val _ = calls.incrementAndGet()
        assertEquals(url, Url("https://pmtiles.test/grid/n90.0s0.0w0.0e90.0.tif"))
        val first = PmTiles.ByteOffset.rawOf(offset).toInt
        Right(image.slice(first, first + PmTiles.ByteCount.rawOf(count).toInt))
    val plan =
      obtained(GebcoSeaFloor.plan(source, settings, PmTiles.ByteCount(2048L), remote, Basemap.Cancellation.never))
    assert(calls.get() > 1)
    assertEquals(plan.parts.size, 1)
    val part = plan.parts.headOption.getOrElse(fail("no grid"))
    assertEquals(part.key, Key("0_0"))
    assertEquals(
      part.runs.map(run =>
        (
          GeoTiff.Row.int(run.firstRow),
          GeoTiff.Rows.int(run.rows),
          GeoTiff.Offset.long(run.offset),
          GeoTiff.Length.int(run.length)
        )
      ),
      Vector((1, 1, 4100L, 4))
    )
    assertEquals(plan.readBytes, PmTiles.ByteCount(4L))
    assertEquals(plan.tiles.map(_.id), Vector(PmTiles.Entry.TileId(0L), PmTiles.Entry.TileId(4L)))

  test("invalid partitions, header limits and cancellation stop before a provider read"):
    val remote = new GebcoSeaFloor.Remote:
      def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
        val _ = (url, offset, count)
        fail("planning must refuse before HTTP")
    Vector(
      BasemapService.Gebco.Degrees(0),
      BasemapService.Gebco.Degrees(-1),
      BasemapService.Gebco.Degrees(91),
      BasemapService.Gebco.Degrees(360)
    ).foreach { degrees =>
      assert(
        GebcoSeaFloor
          .plan(
            source,
            settings.modify(_.degrees).setTo(degrees),
            PmTiles.ByteCount(2048L),
            remote,
            Basemap.Cancellation.never
          )
          .isLeft
      )
    }
    assert(GebcoSeaFloor.plan(source, settings, PmTiles.ByteCount(127L), remote, Basemap.Cancellation.never).isLeft)
    assert(
      GebcoSeaFloor
        .plan(
          source.modify(_.bbox).setTo(Basemap.Status.Bbox("world")),
          settings.modify(_.grids).setTo(BasemapService.Gebco.Grids(1)),
          PmTiles.ByteCount(2048L),
          remote,
          Basemap.Cancellation.never
        )
        .isLeft
    )
    val cancelled = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State = Basemap.Cancellation.State.Cancelled
    assertEquals(
      GebcoSeaFloor.plan(source, settings, PmTiles.ByteCount(2048L), remote, cancelled).left.toOption.map(_.head),
      Some(Basemap.Problem.Cancelled(source.layer.wire))
    )

  test("metadata HTTP failures retain their original problem instead of a generic TIFF error"):
    val problems: Problems = NonEmptyVector.one(Basemap.Problem.Offline(source.layer.wire))
    val remote = new GebcoSeaFloor.Remote:
      def range(url: Url, offset: PmTiles.ByteOffset, count: PmTiles.ByteCount): Either[Problems, Vector[Byte]] =
        val _ = (url, count)
        if offset == PmTiles.ByteOffset(0L) then Right(image.take(128)) else Left(problems)
    assertEquals(
      GebcoSeaFloor.plan(source, settings, PmTiles.ByteCount(2048L), remote, Basemap.Cancellation.never),
      Left(problems)
    )
