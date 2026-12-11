package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.http.{Header, Http, Request, Response, Status, Url}
import com.histmersion.util.storage.{Content, Key}
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong, AtomicReference}
import munit.FunSuite

final class BasemapSpaceSuite extends FunSuite:
  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  private val source = BasemapServiceContract.site.sources.head
  private val archive: Vector[Byte] = BasemapServiceContract.archive

  private val header: PmTiles.Header = obtained(PmTiles.parseHeader(archive.take(127)))

  final private class Space(store: BasemapStore^, free: AtomicLong, zeroAt: Option[Int] = None) extends BasemapStore:
    private val inspected = AtomicInteger(0)
    def inspections: Int = inspected.get()
    export store.{at as _, usable as _, *}
    def at(key: Key): BasemapStore^ = new Space(store.at(key), free, zeroAt)
    def usable: Either[Problems, Option[BasemapStore.Bytes]] =
      val count = inspected.incrementAndGet()
      Right(Some(BasemapStore.Bytes.lifted(if zeroAt.exists(count >= _) then 0L else free.get())))

  private def provider(http: Http, minimum: BasemapStore.Bytes = BasemapStore.Bytes(0L)): HttpBasemapFetch =
    HttpBasemapFetch(
      http,
      BasemapServiceContract.grants,
      Response.Largest(1048576L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L),
      minimumFree = minimum
    )

  private def isData(request: Request, index: PmTiles.Header = header): Boolean = request.headers
    .find(_.name == Header.Name("Range"))
    .map(header => Basemap.Text.rawOf(Basemap.Text.lift.carried(header.value)))
    .flatMap(_.stripPrefix("bytes=").takeWhile(_ != '-').toLongOption)
    .exists(_ >= PmTiles.ByteOffset.rawOf(index.dataOffset))

  private def planned: Long =
    val fetch = provider(Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))))
    Basemap.LayerFetch.Bytes.rawOf(
      obtained(
        fetch.transfer(source, StorageBasemapStore.inMemory, Basemap.DryRun.DryRun, Basemap.Cancellation.never)
      ).bytes
    )

  test("an extract with no disk space stops before tile downloads and preserves the previous archive"):
    val store = StorageBasemapStore.inMemory
    obtained(store.write(source.layer, archive))
    val space = new Space(store, AtomicLong(0L))
    val requested = AtomicReference(Vector.empty[Request])
    val fetch = provider(Http.scripted { request =>
      val _ = requested.updateAndGet(_ :+ request)
      Right(BasemapServiceContract.rangeResponse(request, archive))
    })
    val result = fetch.transfer(source, space, Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assert(result.left.toOption.exists(_.head match
      case Basemap.Problem.Space(_, free, _) => free == BasemapStore.Bytes(0L)
      case _                                 => false))
    assertEquals(store.read(source.layer), Right(Some(archive)))
    assert(space.inspections > 0)
    assert(!requested.get().exists(request => isData(request)))

  test("a dry run reads its plan without inspecting disk space or creating work files"):
    val space = new Space(StorageBasemapStore.inMemory, AtomicLong(0L))
    val fetch = provider(Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))))
    val result = obtained(fetch.transfer(source, space, Basemap.DryRun.DryRun, Basemap.Cancellation.never))
    assertEquals(Basemap.LayerFetch.Written.rawOf(result.written), false)
    assertEquals(space.inspections, 0)
    assertEquals(space.list, Right(Vector.empty))

  test("unfinished parts and the complete replacement must fit above the configured reserve"):
    val bytes = planned
    val store = StorageBasemapStore.inMemory
    val free = bytes + PmTiles.ByteCount.rawOf(header.dataLength) + 99L
    val calls = AtomicInteger(0)
    val fetch = provider(
      Http.scripted { request =>
        if isData(request) then
          val _ = calls.incrementAndGet()
        Right(BasemapServiceContract.rangeResponse(request, archive))
      },
      BasemapStore.Bytes(100L)
    )
    val result =
      fetch.transfer(source, new Space(store, AtomicLong(free)), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(
        Basemap.Problem.Space(
          need = BasemapStore.Bytes.lifted(bytes + PmTiles.ByteCount.rawOf(header.dataLength)),
          free = BasemapStore.Bytes.lifted(free),
          minimum = BasemapStore.Bytes(100L)
        )
      )
    )
    assertEquals(calls.get(), 0)
    val sufficient = new Space(store, AtomicLong(free + 1L))
    assert(
      obtained(
        fetch.transfer(source, sufficient, Basemap.DryRun.Apply, Basemap.Cancellation.never)
      ).written == Basemap.LayerFetch.Written.lifted(raw = true)
    )
    assertEquals(calls.get(), 1)

  test("a 64-bit reserve cannot overflow the space comparison"):
    val fetch = provider(
      Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))),
      BasemapStore.Bytes(Long.MaxValue)
    )
    val store = StorageBasemapStore.inMemory
    val result = fetch.transfer(
      source,
      new Space(store, AtomicLong(Long.MaxValue)),
      Basemap.DryRun.Apply,
      Basemap.Cancellation.never
    )
    assert(result.left.toOption.exists(_.head match
      case Basemap.Problem.Space(_, free, minimum) => free == minimum && minimum == BasemapStore.Bytes(Long.MaxValue)
      case _                                       => false))
    assertEquals(store.list, Right(Vector.empty))

  test("space is checked again immediately before downloading a part"):
    val store = StorageBasemapStore.inMemory
    val space = new Space(store, AtomicLong(1000000L), Some(2))
    val calls = AtomicInteger(0)
    val fetch = provider(Http.scripted { request =>
      if isData(request) then
        val _ = calls.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, archive))
    })
    assert(fetch.transfer(source, space, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
    assertEquals(calls.get(), 0)
    assertEquals(store.list, Right(Vector.empty))

  private def labelSource: BasemapService.LayerSource = BasemapService.LayerSource(
    Basemap.Layer.Labels,
    Url("https://pmtiles.test/{file}.geojson"),
    Basemap.Text("Natural Earth"),
    acquisition = BasemapService.Acquisition.PhysicalNames(
      BasemapService.Names(
        Vector(BasemapService.Names.File("names")),
        BasemapService.Names.Features(16),
        BasemapService.Names.Tiles(16),
        BasemapService.Names.Bytes(1024L),
        BasemapService.Names.Bytes(700L)
      )
    )
  )

  test("Natural Earth rechecks publication space after reading its source"):
    val store = StorageBasemapStore.inMemory
    obtained(store.write(Basemap.Layer.Labels, archive))
    val free = AtomicLong(1000000L)
    val fetch = provider(Http.scripted { _ =>
      free.set(0L)
      Right(
        Response(
          Status(200),
          Vector.empty,
          Content.utf8(
            """{"type":"FeatureCollection","features":[{"properties":{"featurecla":"mountain","name":"Peak","min_label":0},"geometry":{"type":"Point","coordinates":[0,0]}}]}"""
          )
        )
      )
    })
    val result = fetch.transfer(labelSource, new Space(store, free), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assert(result.left.toOption.exists(_.head match
      case Basemap.Problem.Space(_, free, _) => free == BasemapStore.Bytes(0L)
      case _                                 => false))
    assertEquals(store.read(Basemap.Layer.Labels), Right(Some(archive)))

  test("an in-memory store without disk-space information still supports downloads"):
    val store = StorageBasemapStore.inMemory
    val fetch = provider(
      Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))),
      BasemapStore.Bytes(100L)
    )
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)

  private def reference: Vector[Byte] =
    val input = Option(getClass.getResourceAsStream("/master-label-tile.pmtiles")).getOrElse(fail("master archive"))
    try input.readAllBytes().toVector
    finally input.close()

  test("vector trimming reserves both raw and filtered parts before downloading"):
    val original = reference
    val index = obtained(PmTiles.parseHeader(original.take(127)))
    val selected = source.modify(_.drop).setTo(Some(Basemap.VectorDrop("physical")))
    val requests = AtomicInteger(0)
    val fetch = provider(Http.scripted { request =>
      if isData(request, index) then
        val _ = requests.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, original))
    })
    val store = StorageBasemapStore.inMemory
    val output = Basemap.LayerFetch.Bytes.rawOf(
      obtained(fetch.transfer(selected, store, Basemap.DryRun.DryRun, Basemap.Cancellation.never)).bytes
    )
    val required = output + PmTiles.ByteCount.rawOf(index.dataLength) * 2L
    val result = fetch.transfer(
      selected,
      new Space(store, AtomicLong(required - 1L)),
      Basemap.DryRun.Apply,
      Basemap.Cancellation.never
    )
    assertEquals(
      result.left.toOption.map(_.head),
      Some(
        Basemap.Problem.Space(
          need = BasemapStore.Bytes.lifted(required),
          free = BasemapStore.Bytes.lifted(required - 1L),
          minimum = BasemapStore.Bytes(0L)
        )
      )
    )
    assertEquals(requests.get(), 0)
    assertEquals(store.list, Right(Vector.empty))

  test("a vector cut refused for space resumes its saved raw tile without another download"):
    val original = reference
    val index = obtained(PmTiles.parseHeader(original.take(127)))
    val selected = source.modify(_.drop).setTo(Some(Basemap.VectorDrop("physical")))
    val requests = AtomicInteger(0)
    val fetch = provider(Http.scripted { request =>
      if isData(request, index) then
        val _ = requests.incrementAndGet()
      Right(BasemapServiceContract.rangeResponse(request, original))
    })
    val store = StorageBasemapStore.inMemory
    val result = fetch.transfer(
      selected,
      new Space(store, AtomicLong(1000000L), Some(3)),
      Basemap.DryRun.Apply,
      Basemap.Cancellation.never
    )
    assert(result.left.toOption.exists(_.head match
      case Basemap.Problem.Space(_, free, _) => free == BasemapStore.Bytes(0L)
      case _                                 => false))
    assertEquals(requests.get(), 1)
    assertEquals(store.read(source.layer), Right(None))
    assert(
      fetch
        .transfer(selected, new Space(store, AtomicLong(1000000L)), Basemap.DryRun.Apply, Basemap.Cancellation.never)
        .isRight
    )
    assertEquals(requests.get(), 1)

  final private class UnreadableSpace(store: BasemapStore^) extends BasemapStore:
    export store.{usable as _, *}
    def usable: Either[Problems, Option[BasemapStore.Bytes]] = Left(
      NonEmptyVector.one(
        Basemap.Problem.UnreadablePath(Basemap.Text("/private/cache"), Basemap.Text("cannot inspect /private/cache"))
      )
    )

  test("space inspection failures use safe wording without a filesystem path"):
    val store = StorageBasemapStore.inMemory
    val fetch = provider(Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))))
    val result = fetch.transfer(source, new UnreadableSpace(store), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(
        Basemap.Problem.UnreadablePath(
          Basemap.Text("download budget"),
          Basemap.Text("free disk space could not be read")
        )
      )
    )
    assertEquals(store.list, Right(Vector.empty))

  test("publication refusal keeps completed parts and resume reserves only the replacement"):
    val bytes = planned
    val free = AtomicLong(1000000L)
    val store = StorageBasemapStore.inMemory
    obtained(store.write(source.layer, archive))
    val calls = AtomicInteger(0)
    val fetch = provider(Http.scripted { request =>
      if isData(request) then
        val _ = calls.incrementAndGet()
        free.set(bytes - 1L)
      Right(BasemapServiceContract.rangeResponse(request, archive))
    })
    val result = fetch.transfer(source, new Space(store, free), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(
        Basemap.Problem.Space(
          need = BasemapStore.Bytes.lifted(bytes),
          free = BasemapStore.Bytes.lifted(bytes - 1L),
          minimum = BasemapStore.Bytes(0L)
        )
      )
    )
    assertEquals(store.read(source.layer), Right(Some(archive)))
    assert(obtained(store.children(Key(".vector.part"))).nonEmpty)
    free.set(bytes)
    val resumed =
      obtained(fetch.transfer(source, new Space(store, free), Basemap.DryRun.Apply, Basemap.Cancellation.never))
    assertEquals(Basemap.LayerFetch.Bytes.rawOf(resumed.bytes), bytes)
    assertEquals(calls.get(), 1)
    assertEquals(store.children(Key(".vector.part")), Right(Vector.empty))

  test("focus extraction checks the space on its selected store"):
    val store = StorageBasemapStore.inMemory
    val key = Key("terrain-focus/aegean.pmtiles")
    obtained(store.at(key).write(Basemap.Layer.Terrain, archive))
    val selected = source.modify(_.layer).setTo(Basemap.Layer.Terrain).modify(_.destination).setTo(Some(key))
    val fetch = provider(Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))))
    val service = BasemapService(
      new Space(store, AtomicLong(0L)),
      fetch,
      BasemapServiceContract.site,
      BasemapServiceContract.sampler
    )
    assert(service.fetchSource(selected, Basemap.DryRun.Apply, Basemap.Cancellation.never).isLeft)
    assertEquals(store.at(key).read(Basemap.Layer.Terrain), Right(Some(archive)))

  test("an incomplete saved part is counted as a pending download"):
    val bytes = planned
    val store = StorageBasemapStore.inMemory
    val fetch = provider(Http.scripted(request => Right(BasemapServiceContract.rangeResponse(request, archive))))
    assert(
      fetch
        .transfer(
          source,
          new Space(store, AtomicLong(1000000L), Some(3)),
          Basemap.DryRun.Apply,
          Basemap.Cancellation.never
        )
        .isLeft
    )
    val root = obtained(store.children(Key(".vector.part"))).headOption.getOrElse(fail("work identity"))
    val part = obtained(store.children(root)).headOption.getOrElse(fail("completed part"))
    obtained(store.at(part).write(source.layer, Vector[Byte](1, 2)))
    val result =
      fetch.transfer(source, new Space(store, AtomicLong(bytes)), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(
        Basemap.Problem.Space(
          need = BasemapStore.Bytes.lifted(bytes + PmTiles.ByteCount.rawOf(header.dataLength)),
          free = BasemapStore.Bytes.lifted(bytes),
          minimum = BasemapStore.Bytes(0L)
        )
      )
    )
    assertEquals(store.read(source.layer), Right(None))

  test("Natural Earth refuses low space before any source request"):
    val store = StorageBasemapStore.inMemory
    val selected = labelSource
    val calls = AtomicInteger(0)
    val fetch = provider(Http.scripted { _ =>
      val _ = calls.incrementAndGet()
      Right(Response(Status(200), Vector.empty, Content.utf8("{}")))
    })
    val result =
      fetch.transfer(selected, new Space(store, AtomicLong(0L)), Basemap.DryRun.Apply, Basemap.Cancellation.never)
    assertEquals(
      result.left.toOption.map(_.head),
      Some(
        Basemap.Problem.Space(
          BasemapStore.Bytes(1024L),
          BasemapStore.Bytes(0L),
          BasemapStore.Bytes(0L)
        )
      )
    )
    assertEquals(calls.get(), 0)
    assertEquals(store.list, Right(Vector.empty))
