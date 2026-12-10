package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.raster.PmTilesLayout
import com.histmersion.util.http.{Header, Http, Response, Status, Url}
import com.histmersion.util.storage.Content
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicBoolean
import munit.FunSuite

final class NaturalEarthFetchSuite extends FunSuite:
  private def settings: BasemapService.Names = BasemapService.Names(
    files = Vector(BasemapService.Names.File("synthetic")),
    features = BasemapService.Names.Features(16),
    tiles = BasemapService.Names.Tiles(16),
    bytes = BasemapService.Names.Bytes(1024L),
    estimate = BasemapService.Names.Bytes(700L)
  )

  private def source: BasemapService.LayerSource = BasemapService.LayerSource(
    layer = Basemap.Layer.Labels,
    url = Url("https://pmtiles.test/v5.1.2/{file}.geojson"),
    attribution = Basemap.Text("synthetic attribution"),
    maximum = Some(PmTiles.Zoom(0)),
    bbox = Basemap.Status.Bbox("-1,-1,1,1"),
    acquisition = BasemapService.Acquisition.PhysicalNames(settings)
  )

  private def document: String =
    """{"type":"FeatureCollection","features":[
      |{"properties":{"featurecla":"mountain","name":"Inside","min_label":0},"geometry":{"type":"Point","coordinates":[0,0]}},
      |{"properties":{"featurecla":"cape","name":"Margin","min_label":0},"geometry":{"type":"Point","coordinates":[1.5,0]}},
      |{"properties":{"featurecla":"desert","name":"Outside","min_label":0},"geometry":{"type":"Point","coordinates":[100,20]}}
      |]}""".stripMargin

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def stored(store: BasemapStore): Vector[Byte] =
    obtained(store.read(Basemap.Layer.Labels)).getOrElse(fail("no label archive"))

  private def header(bytes: Vector[Byte]): PmTiles.Header = obtained(PmTiles.parseHeader(bytes.take(127)))

  private def provider(http: Http): HttpBasemapFetch = HttpBasemapFetch(
    http,
    BasemapServiceContract.grants,
    Response.Largest(1024L),
    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
    PmTiles.ByteCount(1024L)
  )

  private def upstream(body: String): Http = Http.scripted { request =>
    assertEquals(request.url, Url("https://pmtiles.test/v5.1.2/synthetic.geojson"))
    assert(!request.headers.exists(_.name == Header.Name("Range")))
    Right(Response(Status(200), Vector.empty, Content.utf8(body)))
  }

  test("physical-name dry runs report the configured estimate without contacting the source or writing"):
    val store = StorageBasemapStore.inMemory
    val fetch = provider(Http.scripted(_ => fail("a label dry run must not contact the source")))
    val result = obtained(fetch.transfer(source, store, Basemap.DryRun.DryRun, Basemap.Cancellation.never))
    assertEquals(result.bytes, Basemap.LayerFetch.Bytes(700L))
    assertEquals(Basemap.LayerFetch.Written.rawOf(result.written), false)
    assertEquals(store.read(Basemap.Layer.Labels), Right(None))

  test("label fetch uses the legacy padded layout, keeps the one-degree margin and records metadata"):
    val store = StorageBasemapStore.inMemory
    val result =
      obtained(provider(upstream(document)).transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val bytes = stored(store)
    val found = header(bytes)
    assertEquals(found.dataOffset, PmTiles.ByteOffset.lift.carried(PmTilesLayout.prefix))
    assertEquals(found.addressedTiles, PmTiles.Header.AddressedTiles(1L))
    assertEquals(found.clustered, PmTiles.Header.Clustered.Clustered)
    assertEquals(found.tileType, PmTiles.TileType.Mvt)
    assertEquals(found.minLon, PmTiles.Header.E7(-1.0))
    assertEquals(found.maxLon, PmTiles.Header.E7(1.0))
    assertEquals(Basemap.LayerFetch.Bytes.rawOf(result.bytes), bytes.size.toLong)
    assertEquals(result.sha256, Some(BasemapService.sha256(bytes)))
    val rootEnd = (PmTiles.ByteOffset.rawOf(found.rootOffset) + PmTiles.ByteCount.rawOf(found.rootLength)).toInt
    assert(bytes.slice(rootEnd, PmTiles.ByteOffset.rawOf(found.dataOffset).toInt).forall(_ == 0.toByte))
    val compressed: Vector[Byte] = obtained(PmTiles.slice(bytes, found.metadataOffset, found.metadataLength))
    val plain: Vector[Byte] = obtained(PmTiles.gunzip(compressed))
    val metadata = readFromString[Json](Content.ofVector(plain).text)
    val mine = metadata.asObject.flatMap(_("histmersion")).flatMap(_.asObject).getOrElse(fail("metadata"))
    assertEquals(mine("names").flatMap(_.asNumber).flatMap(_.toInt), Some(2))
    assertEquals(mine("build").flatMap(_.asString), Some("Natural Earth v5.1.2"))
    assertEquals(mine("bbox").flatMap(_.asString), Some("-1.0,-1.0,1.0,1.0"))
    assertEquals(mine("fetchedAt").flatMap(_.asString), Some(Instant.EPOCH.toString))
    assert(
      store.tile(Basemap.Layer.Labels, PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)).exists(_.isDefined)
    )

  test("the generated archive deduplicates payloads and coalesces consecutive identical tile ids"):
    val region = obtained(PmTilesExtract.bounds(Basemap.Status.Bbox("world")))
    val tiles = Vector(
      NaturalEarthTiles.Tile(PmTiles.Entry.TileId(0L), Vector[Byte](1)),
      NaturalEarthTiles.Tile(PmTiles.Entry.TileId(1L), Vector[Byte](1)),
      NaturalEarthTiles.Tile(PmTiles.Entry.TileId(3L), Vector[Byte](1)),
      NaturalEarthTiles.Tile(PmTiles.Entry.TileId(4L), Vector[Byte](2))
    )
    val plan = obtained(
      NaturalEarthArchive.plan(
        source = source.modify(_.maximum).setTo(Some(PmTiles.Zoom(1))),
        region = region,
        labels = Vector.empty,
        tiles = tiles,
        fetched = Instant.EPOCH
      )
    )
    val found = header(plan.head)
    assertEquals(found.addressedTiles, PmTiles.Header.AddressedTiles(4L))
    assertEquals(found.tileEntries, PmTiles.Header.TileEntries(3L))
    assertEquals(found.tileContents, PmTiles.Header.TileContents(2L))
    assertEquals(
      plan.contents,
      Vector(GeneratedArchive.Part.Inline(Vector[Byte](1)), GeneratedArchive.Part.Inline(Vector[Byte](2)))
    )
    val root: Vector[Byte] = obtained(PmTiles.slice(plan.head, found.rootOffset, found.rootLength))
    val entries: Vector[PmTiles.Entry] = obtained(PmTiles.gunzip(root).flatMap(PmTiles.decodeDirectory))
    assertEquals(
      entries.map(entry => (entry.tileId, entry.offset, entry.runLength)),
      Vector(
        (PmTiles.Entry.TileId(0L), PmTiles.ByteOffset(0L), PmTiles.Entry.RunLength(2)),
        (PmTiles.Entry.TileId(3L), PmTiles.ByteOffset(0L), PmTiles.Entry.RunLength(1)),
        (PmTiles.Entry.TileId(4L), PmTiles.ByteOffset(1L), PmTiles.Entry.RunLength(1))
      )
    )

  test("HTTP and JSON failures preserve the previous archive"):
    val broken = Vector(
      Http.scripted(_ => Right(Response(Status(404), Vector.empty, Content.utf8("missing")))),
      upstream("not JSON"),
      upstream("{}")
    )
    broken.foreach { http =>
      val store = StorageBasemapStore.inMemory
      val previous = BasemapServiceContract.archive
      assertEquals(store.write(Basemap.Layer.Labels, previous), Right(()))
      assert(provider(http).transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
      assertEquals(stored(store), previous)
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

  test("cancellation after the first staged write leaves the previous archive intact"):
    val store = StorageBasemapStore.inMemory
    val previous = BasemapServiceContract.archive
    assertEquals(store.write(Basemap.Layer.Labels, previous), Right(()))
    val cancelled = AtomicBoolean(false)
    val cancellation = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State =
        if cancelled.get() then Basemap.Cancellation.State.Cancelled else Basemap.Cancellation.State.Active
    val result = provider(upstream(document)).transfer(
      source,
      new Cancelling(store, cancelled),
      Basemap.DryRun.Apply,
      cancellation
    )
    assertEquals(result.left.toOption.map(_.head), Some(Basemap.Problem.Cancelled(Basemap.Layer.Labels.wire)))
    assertEquals(stored(store), previous)

  test("generation budgets fail before publication"):
    val store = StorageBasemapStore.inMemory
    val bounded = source
      .modify(_.acquisition)
      .setTo(
        BasemapService.Acquisition.PhysicalNames(
          settings.modify(_.features).setTo(BasemapService.Names.Features(1))
        )
      )
    assert(
      provider(upstream(document)).transfer(bounded, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft
    )
    assertEquals(store.read(Basemap.Layer.Labels), Right(None))
