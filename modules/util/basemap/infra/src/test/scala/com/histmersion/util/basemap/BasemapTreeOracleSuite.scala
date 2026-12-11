package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.util.http.{Header, Http, Request, Response, Status, Url}
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong}
import munit.FunSuite

final class BasemapTreeOracleSuite extends FunSuite:
  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/combined-tree/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def credit(name: String): Basemap.Text =
    val reference = resource("https/basemap/" + name + ".pmtiles")
    val header = obtained(PmTiles.parseHeader(reference.take(127)))
    val metadata = obtained(PmTiles.slice(reference, header.metadataOffset, header.metadataLength))
    val document = readFromString[Json](
      Content.ofVector(obtained(PmTiles.decompress(metadata, header.internalCompression))).text
    )
    Basemap.Text.lifted(document.asObject.flatMap(_("attribution")).flatMap(_.asString).getOrElse(fail(name)))

  private def demand(maximum: PmTiles.Zoom): BasemapService.Demand = BasemapService.Demand(
    BasemapService.Demand.Enabled.Enabled,
    maximum,
    BasemapService.Demand.Bytes(1048576L),
    BasemapService.Demand.Seconds(30L),
    BasemapService.Demand.Rate(1000.0),
    BasemapService.Demand.Concurrency(2)
  )

  private def site: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir("Basemap"),
    bbox = Basemap.Status.Bbox("22,35,29,41"),
    fetchCommand = Basemap.Status.FetchCommand("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds(86400),
    focusRegions = Vector(Basemap.Focus.Name("crete") -> Basemap.Status.Bbox("23,34.8,26.5,35.7")),
    terrainDetailZoom = PmTiles.Zoom(5),
    sources = Vector(
      BasemapService.LayerSource(
        Basemap.Layer.Vector,
        Url("https://pmtiles.test/v/{build}"),
        credit("vector"),
        listing = Some(BasemapService.Listing(Url("https://pmtiles.test/builds.json"), Basemap.Text("latest"))),
        maximum = Some(PmTiles.Zoom(4)),
        demand = Some(demand(PmTiles.Zoom(5))),
        drop = Some(
          Basemap.VectorDrop(
            "roads; transit; buildings; boundaries; places; pois +peak +volcano +saddle +mountain_pass +cave_entrance +spring +hot_spring +geyser +waterfall +cliff +glacier"
          )
        )
      ),
      BasemapService.LayerSource(
        Basemap.Layer.Terrain,
        Url("https://pmtiles.test/t"),
        credit("terrain"),
        maximum = Some(PmTiles.Zoom(3)),
        demand = Some(demand(PmTiles.Zoom(5)))
      ),
      BasemapService.LayerSource(
        Basemap.Layer.Labels,
        Url("https://pmtiles.test/ne/{file}.geojson"),
        credit("labels"),
        maximum = Some(PmTiles.Zoom(6)),
        acquisition = BasemapService.Acquisition.PhysicalNames(
          BasemapService.Names(
            Vector(BasemapService.Names.File("ranges"), BasemapService.Names.File("rivers")),
            BasemapService.Names.Features(1024),
            BasemapService.Names.Tiles(1024),
            BasemapService.Names.Bytes(1048576L),
            BasemapService.Names.Bytes(1024L)
          )
        )
      ),
      BasemapService.LayerSource(
        Basemap.Layer.Bathymetry,
        Url("https://pmtiles.test/sea/{z}/{x}/{y}.png"),
        credit("bathymetry"),
        maximum = Some(PmTiles.Zoom(3)),
        demand = Some(demand(PmTiles.Zoom(3))),
        acquisition = BasemapService.Acquisition.Etopo(
          BasemapService.Etopo(
            BasemapService.Etopo.Gap(0L),
            BasemapService.Etopo.Tiles(1024),
            BasemapService.Etopo.Bytes(1024L),
            BasemapService.Etopo.Bytes(0L)
          )
        )
      )
    )
  )

  private def ranged(request: Request, bytes: Vector[Byte]): Response =
    val answer = BasemapServiceContract.rangeResponse(request, bytes)
    Response(
      answer.status,
      answer.headers.filterNot(_.name == Header.Name("ETag")) :+ Header(Header.Name("ETag"), Header.Value("\"v1\"")),
      answer.body
    )

  private def replay(store: BasemapStore^): Unit =
    val demanding = AtomicBoolean(false)
    val ticks = AtomicLong(0L)
    val clock = new Clock:
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
      def instant(): Instant = Instant.ofEpochMilli(millis())
      override def millis(): Long = if demanding.get() then ticks.getAndIncrement() else 0L
    val vector = resource("inputs/vector.pmtiles")
    val terrain = resource("inputs/terrain.pmtiles")
    val http = Http.scripted { request =>
      val url = Basemap.Text.rawOf(Basemap.Text.lift.carried(request.url))
      if url == "https://pmtiles.test/builds.json" then
        Right(
          Response(
            Status(200),
            Vector.empty,
            Content.utf8(
              Vector("20261018.pmtiles" -> 1, "20261019.pmtiles" -> -1)
                .map((name, size) => s"""{"key":"$name","size":$size}""")
                .mkString("[", ",", "]")
            )
          )
        )
      else if url.startsWith("https://pmtiles.test/v/") then Right(ranged(request, vector))
      else if url == "https://pmtiles.test/t" then Right(ranged(request, terrain))
      else if url == "https://pmtiles.test/ne/ranges.geojson" then
        Right(Response(Status(200), Vector.empty, Content.ofVector(resource("inputs/ranges.geojson"))))
      else if url == "https://pmtiles.test/ne/rivers.geojson" then
        Right(Response(Status(200), Vector.empty, Content.ofVector(resource("inputs/rivers.geojson"))))
      else
        url.stripPrefix("https://pmtiles.test/sea/").stripSuffix(".png").split('/').toList match
          case zoom :: column :: row :: Nil =>
            Right(if column == "0" then Response(Status(404), Vector.empty, Content.utf8("missing"))
            else Response(Status(200), Vector.empty, Content.utf8(s"PNG$zoom/$column/$row")))
          case _ => fail(url)
    }
    val service = BasemapService(
      store,
      HttpBasemapFetch(
        http,
        BasemapServiceContract.grants,
        Response.Largest(1048576L),
        clock,
        PmTiles.ByteCount(1024L)
      ),
      site,
      BasemapServiceContract.sampler
    )
    val descriptions = Vector.newBuilder[String]
    def fetched(query: Basemap.FetchQuery): Unit =
      val sources = obtained(service.plan(query))
      descriptions += Basemap.Text.rawOf(BasemapService.description(query, sources, site))
      sources.foreach(source => obtained(service.fetchSource(source, query.dryRun, Basemap.Cancellation.never)))
    fetched(Basemap.FetchQuery(Basemap.Layer.Wires("all"), Basemap.DryRun.Apply))
    fetched(
      Basemap.FetchQuery(Basemap.Layer.Wires("all"), Basemap.DryRun.Apply, focus = Some(Basemap.Focus.Name("crete")))
    )
    fetched(
      Basemap.FetchQuery(
        Basemap.Layer.Wires("terrain"),
        Basemap.DryRun.Apply,
        bbox = Some(Basemap.Status.Bbox("22.5,37.4,23.2,37.9")),
        maxZoom = Some(PmTiles.Zoom(4))
      )
    )
    val originalDescriptions = Content
      .ofVector(resource("inputs/job-descriptions.tsv"))
      .text
      .linesIterator
      .filter(_.startsWith("https\tbasemap-fetch\t"))
      .map(_.stripPrefix("https\tbasemap-fetch\t"))
      .toVector
    assertEquals(originalDescriptions.size, 3)
    assertEquals(descriptions.result(), originalDescriptions)
    demanding.set(true)
    Vector(
      (Basemap.Layer.Vector, 4, 9L, 6L),
      (Basemap.Layer.Vector, 4, 0L, 0L),
      (Basemap.Layer.Terrain, 5, 0L, 0L),
      (Basemap.Layer.Terrain, 5, 1L, 1L),
      (Basemap.Layer.Bathymetry, 3, 4L, 3L)
    ).foreach { (layer, zoom, column, row) =>
      obtained(
        service.tile(
          layer.wire,
          PmTiles.Zoom.lifted(zoom),
          PmTiles.TileColumn.lifted(column),
          PmTiles.TileRow.lifted(row),
          layers = None,
          keys = None
        )
      )
    }
    val _ = obtained(
      service.remove(Basemap.RemoveQuery(Basemap.Layer.Wires("none"), focus = Some(Basemap.Focus.Name("crete"))))
    )
    val actual = Vector.newBuilder[String]
    actual += "directory\tbasemap"
    def visit(key: Key): Unit =
      val path = "basemap/" + Basemap.Text.rawOf(Basemap.Text.lift.carried(key))
      obtained(store.statKey(key)) match
        case None =>
          actual += s"directory\t$path"
          obtained(store.children(key)).foreach(visit)
        case Some(stat) =>
          val bytes = obtained(store.range(key, PmTiles.ByteOffset(0L), PmTiles.ByteCount.lift.carried(stat.bytes)))
          val expected = resource("https/" + path)
          assertEquals(BasemapService.sha256(bytes), BasemapService.sha256(expected), path)
          assertEquals(bytes.size, expected.size, path)
          assert(bytes == expected, path)
          actual += s"file\t$path\t${bytes.size}\t${Basemap.Text.rawOf(BasemapService.sha256(bytes))}"
    obtained(store.list).foreach(visit)
    val expected = Content.ofVector(resource("https-manifest.tsv")).text.linesIterator.toVector
    assertEquals(actual.result().sortBy(_.split('\t')(1)), expected)

  test("the complete combined workload matches the original tree and every file in memory"):
    replay(StorageBasemapStore.inMemory)

  test("a labels-only dry run retains its requested bbox and omits the label zoom"):
    val query = Basemap.FetchQuery(
      Basemap.Layer.Wires("labels"),
      Basemap.DryRun.DryRun,
      bbox = Some(Basemap.Status.Bbox("22, 35, 29, 41"))
    )
    val sources = site.sources.filter(_.layer == Basemap.Layer.Labels)
    assertEquals(
      BasemapService.description(query, sources, site),
      Basemap.Text("dry run: terrain base map — labels, bbox 22, 35, 29, 41, zoom ≤ ")
    )

  test("the complete combined workload matches the original tree and every mounted file"):
    val root = Root.lift.carried(Basemap.Text("target/util-basemap-infra-tests/combined-tree-mounted"))
    val files = obtained(Files.mount(Location.Basemap, root))
    obtained(files.list(Key.Root)).foreach(key => obtained(files.delete(key)))
    replay(StorageBasemapStore(files))
