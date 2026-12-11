package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.util.http.{Header, Http, Request, Response, Status, Url}
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class RangeExtractOracleSuite extends FunSuite:
  private val modes: Vector[String] = Vector("vector-trim", "vector-keep-all", "vector-numeric", "terrain", "focus")

  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/range-extract/" + name)).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private def replay(mode: String)(check: (Vector[Byte], Vector[Byte], Vector[Request]) => Unit): Unit =
    val vector = mode.startsWith("vector-")
    val focus = mode == "focus"
    val reference = resource(mode + ".pmtiles")
    val input = resource(if vector then "vector-input.pmtiles" else "terrain-input.pmtiles")
    val header = obtained(PmTiles.parseHeader(reference.take(127)))
    val stored = obtained(PmTiles.slice(reference, header.metadataOffset, header.metadataLength))
    val document = readFromString[Json](
      Content.ofVector(obtained(PmTiles.decompress(stored, header.internalCompression))).text
    ).asObject.getOrElse(fail("reference metadata object"))
    val attribution = document("attribution").flatMap(_.asString).getOrElse(fail("reference attribution"))
    val requests = AtomicReference(Vector.empty[Request])
    val http = Http.scripted { request =>
      val _ = requests.updateAndGet(_ :+ request)
      if request.url == Url("https://pmtiles.test/builds.json") then
        Right(Response(Status(200), Vector.empty, Content.utf8("""[{"key":"fixture.pmtiles"}]""")))
      else
        val answer = BasemapServiceContract.rangeResponse(request, input)
        Right(
          Response(
            answer.status,
            answer.headers.filterNot(_.name == Header.Name("ETag")) :+
              Header(Header.Name("ETag"), Header.Value("fixture-archive")),
            answer.body
          )
        )
    }
    val source = BasemapService.LayerSource(
      layer = if vector then Basemap.Layer.Vector else Basemap.Layer.Terrain,
      url = if vector then Url("https://pmtiles.test/{build}") else Url("https://pmtiles.test/terrain.pmtiles"),
      attribution = Basemap.Text.lifted(attribution),
      listing = Option.when(vector)(
        BasemapService.Listing(Url("https://pmtiles.test/builds.json"), Basemap.Text("fixture.pmtiles"))
      ),
      maximum = Some(PmTiles.Zoom(5)),
      bbox = if focus then Basemap.Status.Bbox("0,0,90,90")
      else if mode == "vector-numeric" then Basemap.Status.Bbox("-180,-90,180,90")
      else Basemap.Status.Bbox("world"),
      minimum = Option.when(focus)(PmTiles.Zoom(2)),
      destination = Option.when(focus)(Key("terrain-focus/oracle.pmtiles")),
      keepAll = if mode == "vector-keep-all" then Basemap.KeepAll.KeepAll else Basemap.KeepAll.Trim,
      drop = Option.when(vector)(Basemap.VectorDrop("physical"))
    )
    val store = StorageBasemapStore.inMemory
    val target: BasemapStore^ = source.destination match
      case None      => store
      case Some(key) => store.at(key)
    val fetch = HttpBasemapFetch(
      http,
      BasemapServiceContract.grants,
      Response.Largest(1048576L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    val written = obtained(fetch.transfer(source, target, Basemap.DryRun.Apply, Basemap.Cancellation.never))
    val actual: Vector[Byte] = obtained(target.read(source.layer)).getOrElse(fail("published extract"))
    assertEquals(written.sha256, Some(BasemapService.sha256(actual)))
    val expectedKey = source.destination.getOrElse(store.keyOf(source.layer))
    assertEquals(obtained(store.list), Vector(if focus then Key("terrain-focus") else expectedKey))
    if focus then assertEquals(obtained(store.children(Key("terrain-focus"))), Vector(expectedKey))
    check(actual, reference, requests.get())

  modes.foreach { mode =>
    test(s"$mode matches every archive byte from the pinned original service"):
      replay(mode) { (actual, expected, _) =>
        val difference = actual.zip(expected).indexWhere((left, right) => left != right)
        assertEquals(actual.size, expected.size, s"first differing byte: $difference")
        assertEquals(BasemapService.sha256(actual), BasemapService.sha256(expected))
        assert(actual == expected)
      }
  }

  test("every extraction uses the original coalesced tile requests across the payload gap"):
    modes.foreach { mode =>
      replay(mode) { (_, _, requests) =>
        val recorded = Content
          .ofVector(resource(mode + ".requests.tsv"))
          .text
          .linesIterator
          .map(_.split('\t').toVector)
          .collect { case Vector("download", _, offset, count) =>
            val start = offset.toLong
            s"bytes=$start-${start + count.toLong - 1L}"
          }
          .toVector
        val ranges = requests
          .flatMap(_.headers.find(_.name == Header.Name("Range")))
          .map { header =>
            Basemap.Text.rawOf(Basemap.Text.lift.carried(header.value))
          }
          .filter { value =>
            value.stripPrefix("bytes=").takeWhile(_ != '-').toLongOption.exists(_ >= 16384L)
          }
        assertEquals(ranges, recorded, mode)
      }
    }
