package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Response, Status, Url}
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}
import munit.FunSuite

final class EtopoFetchSuite extends FunSuite:
  private def settings: BasemapService.Etopo = BasemapService.Etopo(
    gap = BasemapService.Etopo.Gap(0L),
    tiles = BasemapService.Etopo.Tiles(262144),
    estimate = BasemapService.Etopo.Bytes(81920L),
    minimumFree = BasemapService.Etopo.Bytes(100L)
  )

  private def source: BasemapService.LayerSource = BasemapService.LayerSource(
    layer = Basemap.Layer.Bathymetry,
    url = Url("https://pmtiles.test/terrarium/{z}/{x}/{y}.png"),
    attribution = Basemap.Text("synthetic attribution"),
    maximum = Some(PmTiles.Zoom(1)),
    acquisition = BasemapService.Acquisition.Etopo(settings)
  )

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def provider(http: Http, clock: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)): HttpBasemapFetch =
    HttpBasemapFetch(http, BasemapServiceContract.grants, Response.Largest(1024L), clock, PmTiles.ByteCount(2L))

  private def fetched(store: BasemapStore): Vector[Byte] =
    obtained(store.read(Basemap.Layer.Bathymetry)).getOrElse(fail("no bathymetry archive"))

  private def ready: Response = Response(Status(200), Vector.empty, Content.ofVector(Vector[Byte](1, 2, 3)))

  private def demanded: BasemapService.LayerSource = source
    .modify(_.demand)
    .setTo(
      Some(
        BasemapService.Demand(
          enabled = BasemapService.Demand.Enabled.Enabled,
          maximum = PmTiles.Zoom(7),
          cacheBytes = BasemapService.Demand.Bytes(1024L),
          retrySeconds = BasemapService.Demand.Seconds(30L),
          requestsPerSecond = BasemapService.Demand.Rate(1e9),
          concurrency = BasemapService.Demand.Concurrency(2)
        )
      )
    )

  test("demanded bathymetry makes one template GET and its tile survives an offline restart"):
    val store = StorageBasemapStore.inMemory
    val calls = AtomicInteger(0)
    val http = Http.scripted { request =>
      val _ = calls.incrementAndGet()
      assertEquals(request.url, Url("https://pmtiles.test/terrarium/1/1/0.png"))
      assertEquals(request.headers, Vector.empty)
      Right(ready)
    }
    val online = provider(http)
    val expected = Some(
      Basemap.TileAnswer
        .Found(Vector[Byte](1, 2, 3), PmTiles.TileType.Png.mime, Basemap.TileAnswer.GzipEncoded.lifted(raw = false))
    )
    assertEquals(
      online.tile(demanded, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
      Right(expected)
    )
    val offline = provider(Http.scripted(_ => fail("the persisted tile must not ask the provider")))
    assertEquals(
      offline.tile(demanded, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
      Right(expected)
    )
    assertEquals(calls.get(), 1)
    assertEquals(store.at(Key("sea-cache/tiles/1/1/0.png")).read(source.layer), Right(Some(Vector[Byte](1, 2, 3))))

  test("demanded template 404s persist as empty tiles, while failed and oversized answers are not cached"):
    val store = StorageBasemapStore.inMemory
    val absent = provider(Http.scripted(_ => Right(Response(Status(404), Vector.empty, Content.utf8("missing")))))
    val expected = Right(Some(Basemap.TileAnswer.Empty(PmTiles.TileType.Png.mime)))
    assertEquals(absent.tile(demanded, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)), expected)
    val offline = provider(Http.scripted(_ => fail("a saved 404 makes no request")))
    assertEquals(offline.tile(demanded, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)), expected)
    Vector(
      Response(Status(503), Vector.empty, Content.utf8("unavailable")),
      Response(Status(200), Vector.empty, Content.ofVector(Vector.fill(1025)(1.toByte)))
    ).foreach { response =>
      val clean = StorageBasemapStore.inMemory
      assert(
        provider(Http.scripted(_ => Right(response)))
          .tile(demanded, clean, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
          .isLeft
      )
      assertEquals(clean.list, Right(Vector.empty))
    }

  test("template demands preserve the checked-host policy and configured zoom ceiling"):
    val store = StorageBasemapStore.inMemory
    val http = Http.scripted(_ => fail("the refused demand must make no HTTP request"))
    val denied = demanded.modify(_.url).setTo(Url("https://denied.test/{z}/{x}/{y}.png"))
    assert(provider(http).tile(denied, store, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)).isLeft)
    assertEquals(
      provider(http).tile(demanded, store, PmTiles.Zoom(8), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
      Right(None)
    )
    assertEquals(store.list, Right(Vector.empty))

  private def staged(store: BasemapStore): Vector[Key] =
    obtained(store.children(Key(".bathymetry.part"))).flatMap(root => obtained(store.children(root)))

  test("world coverage includes all zooms in Hilbert order and enforces the tile budget before allocation"):
    val region = obtained(PmTilesExtract.bounds(Basemap.Status.Bbox("world")))
    val tiles = obtained(SeaFloorTiles.plan(region, PmTiles.Zoom(7), settings.tiles))
    assertEquals(tiles.size, 21845)
    assertEquals(tiles.map(tile => PmTiles.Entry.TileId.rawOf(tile.id)), (0L until 21845L).toVector)
    assert(SeaFloorTiles.plan(region, PmTiles.Zoom(14), BasemapService.Etopo.Tiles(16)).isLeft)
    assert(SeaFloorTiles.plan(region, PmTiles.Zoom(-1), settings.tiles).isLeft)
    assert(SeaFloorTiles.plan(region, PmTiles.Zoom(15), settings.tiles).isLeft)

  test("dry runs report the 80-KiB-per-tile estimate without reading a source or writing work files"):
    val store = StorageBasemapStore.inMemory
    val result = obtained(
      provider(Http.scripted(_ => fail("unexpected request")))
        .transfer(source, store, Basemap.DryRun.DryRun, Basemap.Cancellation.never)
    )
    assertEquals(result.bytes, Basemap.LayerFetch.Bytes(5L * 81920L))
    assertEquals(result.written, Basemap.LayerFetch.Written.lifted(raw = false))
    assertEquals(store.list, Right(Vector.empty))

  test("template tiles retain PNG bytes, omit missing tiles and deduplicate consecutive contents"):
    val store = StorageBasemapStore.inMemory
    val calls = AtomicInteger(0)
    val http = Http.scripted { request =>
      val _ = calls.incrementAndGet()
      val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(request.url))
      val answer = if url.endsWith("/1/1/0.png") then Response(Status(404), Vector.empty, Content.utf8("missing"))
      else if url.endsWith("/0/0/0.png") then Response(Status(200), Vector.empty, Content.ofVector(Vector[Byte](8)))
      else if url.endsWith("/1/1/1.png") then Response(Status(200), Vector.empty, Content.ofVector(Vector[Byte](9)))
      else ready
      Right(answer)
    }
    val result = obtained(provider(http).transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val bytes = fetched(store)
    val header = obtained(PmTiles.parseHeader(bytes.take(127)))
    assertEquals(calls.get(), 5)
    assertEquals(header.tileType, PmTiles.TileType.Png)
    assertEquals(header.tileCompression, PmTiles.Compression.None)
    assertEquals(header.addressedTiles, PmTiles.Header.AddressedTiles(4L))
    assertEquals(header.tileEntries, PmTiles.Header.TileEntries(3L))
    assertEquals(header.tileContents, PmTiles.Header.TileContents(3L))
    assertEquals(header.dataOffset, PmTiles.ByteOffset(16384L))
    assertEquals(result.bytes, Basemap.LayerFetch.Bytes.lifted(bytes.size.toLong))
    assertEquals(result.sha256, Some(BasemapService.sha256(bytes)))
    assertEquals(
      obtained(store.tile(Basemap.Layer.Bathymetry, PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L))),
      Some(
        Basemap.TileAnswer
          .Found(Vector[Byte](1, 2, 3), PmTiles.TileType.Png.mime, Basemap.TileAnswer.GzipEncoded.lifted(raw = false))
      )
    )
    assertEquals(
      store.tile(Basemap.Layer.Bathymetry, PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
      Right(Some(Basemap.TileAnswer.Empty(PmTiles.TileType.Png.mime)))
    )
    val metadataBytes = obtained(PmTiles.slice(bytes, header.metadataOffset, header.metadataLength))
    val metadata = readFromString[Json](Content.ofVector(obtained(PmTiles.gunzip(metadataBytes))).text)
    val mine = metadata.asObject.flatMap(_("histmersion")).flatMap(_.asObject).getOrElse(fail("metadata"))
    assertEquals(mine("build").flatMap(_.asString), Some("ETOPO1 (Mapzen terrain tiles)"))
    assertEquals(mine("fetchedAt").flatMap(_.asString), Some(Instant.EPOCH.toString))
    assertEquals(staged(store), Vector.empty)

  test("a failed acquisition resumes both successful tiles and saved 404 results"):
    val store = StorageBasemapStore.inMemory
    val previous = BasemapServiceContract.archive
    assertEquals(store.write(Basemap.Layer.Bathymetry, previous), Right(()))
    val calls = AtomicInteger(0)
    val first = provider(Http.scripted { _ =>
      calls.incrementAndGet() match
        case 1 => Right(ready)
        case 2 => Right(Response(Status(404), Vector.empty, Content.utf8("missing")))
        case _ => Right(Response(Status(500), Vector.empty, Content.utf8("broken")))
    })
    assert(first.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
    assertEquals(fetched(store), previous)
    assertEquals(staged(store).size, 2)
    val resumed = AtomicInteger(0)
    val second = provider(Http.scripted { _ =>
      val _ = resumed.incrementAndGet()
      Right(ready)
    })
    assert(second.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    assertEquals(resumed.get(), 3)
    assertEquals(staged(store), Vector.empty)

  final private class LowSpace(store: BasemapStore^) extends BasemapStore:
    export store.{usable as _, *}
    def usable: Either[Problems, Option[BasemapStore.Bytes]] = Right(Some(BasemapStore.Bytes(819299L)))

  test("the disk reserve covers both staged tiles and output before the first request"):
    val store = StorageBasemapStore.inMemory
    val result = provider(Http.scripted(_ => fail("insufficient space must precede HTTP")))
      .transfer(source, new LowSpace(store), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(Basemap.Problem.Space(BasemapStore.Bytes(819200L), BasemapStore.Bytes(819299L), BasemapStore.Bytes(100L)))
    )
    assertEquals(store.list, Right(Vector.empty))

  final private class Changing(store: BasemapStore^, replacement: Vector[Byte]) extends BasemapStore:
    export store.{writeStreaming as _, *}
    def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit] =
      val key = staged(store).headOption.getOrElse(fail("no staged tiles"))
      store.at(key).write(layer, replacement).flatMap(_ => store.writeStreaming(layer, producer))

  test("changed, truncated and extended staged files cannot replace the previous archive"):
    Vector(Vector[Byte](9, 9, 9), Vector[Byte](1, 2), Vector[Byte](1, 2, 3, 4)).foreach { replacement =>
      val store = StorageBasemapStore.inMemory
      val previous = BasemapServiceContract.archive
      assertEquals(store.write(Basemap.Layer.Bathymetry, previous), Right(()))
      assert(
        provider(Http.scripted(_ => Right(ready)))
          .transfer(source, new Changing(store, replacement), Basemap.DryRun.Apply, Basemap.Cancellation.never)
          .isLeft
      )
      assertEquals(fetched(store), previous)
      assert(staged(store).nonEmpty)
    }

  final private class Cancelling(store: BasemapStore^, cancelled: AtomicBoolean) extends BasemapStore:
    export store.{writeStreaming as _, *}
    def writeStreaming(layer: Basemap.Layer, producer: BasemapStore.Producer^): Either[Problems, Unit] =
      val stopping = new BasemapStore.Producer:
        def produce(writer: BasemapStore.Writer^): Either[Problems, Unit] =
          val observing = new BasemapStore.Writer:
            def append(bytes: Vector[Byte]): Either[Problems, Unit] = writer.append(bytes).map(_ => cancelled.set(true))
          producer.produce(observing)
      store.writeStreaming(layer, stopping)

  test("cancellation while streaming leaves the previous archive and reusable work intact"):
    val store = StorageBasemapStore.inMemory
    val previous = BasemapServiceContract.archive
    assertEquals(store.write(Basemap.Layer.Bathymetry, previous), Right(()))
    val cancelled = AtomicBoolean(false)
    val cancellation = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State =
        if cancelled.get() then Basemap.Cancellation.State.Cancelled else Basemap.Cancellation.State.Active
    val result = provider(Http.scripted(_ => Right(ready)))
      .transfer(source, new Cancelling(store, cancelled), Basemap.DryRun.Apply, cancellation)
    assertEquals(result.left.toOption.map(_.head), Some(Basemap.Problem.Cancelled(source.layer.wire)))
    assertEquals(fetched(store), previous)
    assertEquals(staged(store).size, 5)

  test("generated archives reject duplicate or descending tile identifiers"):
    val region = obtained(PmTilesExtract.bounds(Basemap.Status.Bbox("world")))
    val template = GeneratedArchive.header(region, PmTiles.Zoom(1), PmTiles.TileType.Png, PmTiles.Compression.None)
    val a = GeneratedArchive.Tile.inline(PmTiles.Entry.TileId(1L), Vector[Byte](1))
    val b = GeneratedArchive.Tile.inline(PmTiles.Entry.TileId(0L), Vector[Byte](2))
    assert(GeneratedArchive.plan(template, Vector(a, a), Json.obj()).isLeft)
    assert(GeneratedArchive.plan(template, Vector(a, b), Json.obj()).isLeft)
