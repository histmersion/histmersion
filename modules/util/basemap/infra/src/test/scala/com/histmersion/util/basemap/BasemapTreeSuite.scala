package com.histmersion
package util.basemap

import util.http.{Header, Http, Request, Response, Status, Url}
import util.storage.{Content, Files, Key, Location, Root}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong}

final class BasemapTreeSuite extends FunSuite:
  import BasemapTreeSuite.*

  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/combined-tree/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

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
    language = Basemap.Language("en"),
    focusRegions = Vector(Basemap.Focus.Name("crete") -> Basemap.Status.Bbox("23,34.8,26.5,35.7")),
    terrainDetailZoom = PmTiles.Zoom(5),
    sources = Vector(
      BasemapService.LayerSource(
        Basemap.Layer.Vector,
        Url("https://pmtiles.test/v/{build}"),
        Basemap.Text("vector credit"),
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
        Basemap.Text("terrain credit"),
        maximum = Some(PmTiles.Zoom(3)),
        demand = Some(demand(PmTiles.Zoom(5)))
      ),
      BasemapService.LayerSource(
        Basemap.Layer.Labels,
        Url("https://pmtiles.test/ne/{file}.geojson"),
        Basemap.Text("labels credit"),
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
        Basemap.Text("bathymetry credit"),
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

  private def replay(store: BasemapStore^): Map[String, Option[Vector[Byte]]] =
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
    assertEquals(descriptions.result(), jobDescriptions)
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
    val tree = Map.newBuilder[String, Option[Vector[Byte]]]
    def visit(key: Key): Unit =
      val path = Basemap.Text.rawOf(Basemap.Text.lift.carried(key))
      obtained(store.statKey(key)) match
        case None =>
          tree += path -> None
          obtained(store.children(key)).foreach(visit)
        case Some(stat) =>
          tree += path -> Some(
            obtained(store.range(key, PmTiles.ByteOffset(0L), PmTiles.ByteCount.lift.carried(stat.bytes)))
          )
    obtained(store.list).foreach(visit)
    tree.result()

  private def file(tree: Map[String, Option[Vector[Byte]]], path: String): Vector[Byte] =
    tree.get(path).flatten.getOrElse(fail(s"no file $path"))

  private def assertTree(tree: Map[String, Option[Vector[Byte]]]): Unit =
    assertEquals(tree.keySet, expectedPaths)
    assertEquals(tree.collect { case (path, None) => path }.toSet, expectedPaths.filterNot(_.contains('.')))
    val vectorInput = resource("inputs/vector.pmtiles")
    val terrainInput = resource("inputs/terrain.pmtiles")
    val vectorSource = obtained(ArchiveTiles.read(vectorInput))
    val terrainSource = obtained(ArchiveTiles.read(terrainInput))
    def archive(path: String): ArchiveTiles = obtained(ArchiveTiles.read(file(tree, path)))
    val vector = archive("vector.pmtiles")
    assertEquals((vector.header.tileType, vector.maxZoom), (vectorSource.header.tileType, 4))
    assertEquals(vector.attribution, Some("vector credit"))
    val terrain = archive("terrain.pmtiles")
    assertEquals((terrain.header.tileType, terrain.maxZoom), (terrainSource.header.tileType, 3))
    terrain.tiles.keySet.foreach(address =>
      assertEquals(terrain.tiles(address), terrainSource.tiles(address), address.toString)
    )
    val labels = archive("labels.pmtiles")
    assertEquals((labels.header.tileType, labels.attribution), (PmTiles.TileType.Mvt, Some("labels credit")))
    assert(labels.tiles.nonEmpty)
    val bathymetry = archive("bathymetry.pmtiles")
    assertEquals((bathymetry.header.tileType, bathymetry.maxZoom), (PmTiles.TileType.Png, 3))
    bathymetry.tiles.keySet.foreach { address =>
      assertNotEquals(address.column, 0L)
      assertEquals(
        Content.ofVector(bathymetry.tiles(address)).text,
        s"PNG${address.zoom.toString}/${address.column.toString}/${address.row.toString}"
      )
    }
    val focus = archive("terrain-focus/bbox-22p5-37p4-23p2-37p9.pmtiles")
    assertEquals((focus.minZoom, focus.maxZoom), (4, 4))
    assert(focus.tiles.nonEmpty)
    focus.tiles.keySet.foreach(address =>
      assertEquals(focus.tiles(address), terrainSource.tiles(address), address.toString)
    )
    assert(!tree.keySet.exists(_.contains("crete")))
    Vector("terrain-cache/tiles/5/0/0.webp" -> (5, 0L, 0L), "terrain-cache/tiles/5/1/1.webp" -> (5, 1L, 1L))
      .foreach { (path, at) =>
        val (zoom, column, row) = at
        assertEquals(
          file(tree, path),
          terrainSource.tiles(ArchiveTiles.Address(zoom = zoom, column = column, row = row)),
          path
        )
      }
    val dropped = site.sources.flatMap(_.drop).headOption.getOrElse(fail("vector drop"))
    assertEquals(
      ArchiveTiles.decoded(file(tree, "vector-cache/tiles/4/0/0.mvt")),
      ArchiveTiles.decoded(
        obtained(
          VectorTiles.drop(
            vectorSource.tiles(ArchiveTiles.Address(zoom = 4, column = 0L, row = 0L)),
            vectorSource.header.tileCompression,
            dropped
          )
        )
      )
    )
    assertEquals(file(tree, "terrain-cache/remote/head.bin"), terrainInput.take(16384))
    assertEquals(file(tree, "vector-cache/remote/head.bin"), vectorInput.take(16384))
    assertEquals(
      Content.ofVector(file(tree, "terrain-cache/remote/remote.json")).text,
      s"""{"url":"https://pmtiles.test/t","size":${terrainInput.size.toString},"etag":"\\"v1\\""}"""
    )
    assertEquals(
      Content.ofVector(file(tree, "vector-cache/remote/remote.json")).text,
      s"""{"url":"https://pmtiles.test/v/20261019.pmtiles","size":${vectorInput.size.toString},"etag":"\\"v1\\""}"""
    )

  test("the combined workload writes every layer, focus and cache it should, in memory and on disk alike"):
    val memory = replay(StorageBasemapStore.inMemory)
    assertTree(memory)
    val root = Root.lift.carried(Basemap.Text("target/util-basemap-infra-tests/combined-tree-mounted"))
    val files = obtained(Files.mount(Location.Basemap, root))
    obtained(files.list(Key.Root)).foreach(key => obtained(files.delete(key)))
    val mounted = replay(StorageBasemapStore(files))
    assertEquals(mounted, memory)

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

object BasemapTreeSuite:
  def jobDescriptions: Vector[String] = Vector(
    "terrain base map — vector + terrain + labels + bathymetry, bbox 22,35,29,41, zoom ≤ 4 (vector) / 3 (terrain) / 3 (sea floor, etopo1)",
    "terrain base map — the relief of focus region 'crete' (23.0,34.8,26.5,35.7), zoom 4–5",
    "terrain base map — the relief of focus region 'bbox-22p5-37p4-23p2-37p9' (22.5,37.4,23.2,37.9), zoom 4–4"
  )

  def expectedPaths: Set[String] = Set(
    "bathymetry.pmtiles",
    "labels.pmtiles",
    "terrain-cache",
    "terrain-cache/remote",
    "terrain-cache/remote/head.bin",
    "terrain-cache/remote/remote.json",
    "terrain-cache/tiles",
    "terrain-cache/tiles/5",
    "terrain-cache/tiles/5/0",
    "terrain-cache/tiles/5/0/0.webp",
    "terrain-cache/tiles/5/1",
    "terrain-cache/tiles/5/1/1.webp",
    "terrain-focus",
    "terrain-focus/bbox-22p5-37p4-23p2-37p9.pmtiles",
    "terrain.pmtiles",
    "vector-cache",
    "vector-cache/remote",
    "vector-cache/remote/head.bin",
    "vector-cache/remote/remote.json",
    "vector-cache/tiles",
    "vector-cache/tiles/4",
    "vector-cache/tiles/4/0",
    "vector-cache/tiles/4/0/0.mvt",
    "vector.pmtiles"
  )
