package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.util.http.{Http, Response, Status, Url}
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.Content
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class NaturalEarthOracleSuite extends FunSuite:
  private def resource(directory: String, name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/" + directory + "/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def replay(directory: String, world: Boolean): Unit =
    val reference = resource(directory = directory, name = "master.pmtiles")
    val header: PmTiles.Header = obtained(PmTiles.parseHeader(reference.take(127)))
    val metadata: Vector[Byte] = obtained(PmTiles.slice(reference, header.metadataOffset, header.metadataLength))
    val plain: Vector[Byte] = obtained(PmTiles.decompress(metadata, header.internalCompression))
    val document: Json = readFromString[Json](Content.ofVector(plain).text)
    val root = document.asObject.getOrElse(fail("master metadata object"))
    val mine = root("histmersion").flatMap(_.asObject).getOrElse(fail("master metadata"))
    def field(name: String): String = mine(name).flatMap(_.asString).getOrElse(fail(name))
    val at = Instant.parse(field("fetchedAt"))
    val filenames: Vector[String] =
      if world then
        readFromString[Json](Content.ofVector(resource(directory = directory, name = "files.json")).text).asArray
          .getOrElse(fail("world file list"))
          .map(_.asString.getOrElse(fail("world file name")))
      else Vector("synthetic")
    val source = BasemapService.LayerSource(
      layer = Basemap.Layer.Labels,
      url = Url.lift.carried(Basemap.Text.lifted(field("source"))),
      attribution = Basemap.Text.lifted(root("attribution").flatMap(_.asString).getOrElse(fail("attribution"))),
      maximum = Some(header.maxZoom),
      bbox = Basemap.Status.Bbox.lifted(field("bbox")),
      acquisition = BasemapService.Acquisition.PhysicalNames(
        BasemapService.Names(
          files = filenames.map(name => BasemapService.Names.File.lift.carried(Basemap.Text.lifted(name))),
          features = if world then BasemapService.Names.Features(100000) else BasemapService.Names.Features(16),
          tiles = if world then BasemapService.Names.Tiles(262144) else BasemapService.Names.Tiles(1024),
          bytes = if world then BasemapService.Names.Bytes(67108864L) else BasemapService.Names.Bytes(1048576L),
          estimate = BasemapService.Names.Bytes(700L)
        )
      )
    )
    val inputs = filenames.map { name =>
      val bytes: Vector[Byte] =
        if world then
          obtained(
            PmTiles.gunzip(
              resource(directory = directory, name = name + ".geojson.gz"),
              PmTiles.ByteCount(67108864L)
            )
          )
        else resource(directory = directory, name = "synthetic.geojson")
      name -> Content.ofVector(bytes)
    }.toMap
    val http = Http.scripted { request =>
      val name = Basemap.Text
        .rawOf(Basemap.Text.lift.carried(request.url))
        .split('/')
        .lastOption
        .getOrElse(fail("requested filename"))
        .stripSuffix(".geojson")
      Right(Response(Status(200), Vector.empty, inputs.getOrElse(name, fail(name))))
    }
    val grants =
      Grants(
        hosts = Vector(Url.Host("raw.githubusercontent.com")),
        roots = Vector.empty,
        tools = Vector.empty,
        extensions = Vector.empty
      )
    val fetch = HttpBasemapFetch(
      http,
      grants,
      if world then Response.Largest(67108864L) else Response.Largest(65536L),
      Clock.fixed(at, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val store = StorageBasemapStore.inMemory
    val written = obtained(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val generated: Vector[Byte] = obtained(store.read(Basemap.Layer.Labels)).getOrElse(fail("generated archive"))
    var difference = -1
    var index = 0
    while index < generated.size.min(reference.size) && difference < 0 do
      if generated(index) != reference(index) then difference = index
      index += 1
    assertEquals(generated.size, reference.size, s"first differing byte: $difference")
    assertEquals(
      BasemapService.sha256(generated),
      BasemapService.sha256(reference),
      s"first differing byte: $difference"
    )
    assert(generated == reference)
    assertEquals(written.sha256, Some(BasemapService.sha256(reference)))

  test("physical-name generation matches the complete archive from pinned master byte for byte"):
    replay(directory = "naturalearth", world = false)

  if Option(getClass.getResource("/naturalearth-world/master.pmtiles")).isDefined then
    test("full world physical-name generation matches all pinned master archive bytes"):
      replay(directory = "naturalearth-world", world = true)
