package com.histmersion
package util.basemap

import util.database.SharedState
import util.http.{Address, Client, Header, Http, HttpProblem, Request, Response, Status, Url}
import util.storage.{Content, Key}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class BasemapRangeSuite extends FunSuite:
  private val site = BasemapServiceContract.site
  private val grants = BasemapServiceContract.grants
  private val archive: Vector[Byte] = BasemapServiceContract.archive

  test("a redirect to an ungranted host stops before making the second request"):
    val calls = AtomicReference(Vector.empty[Url])
    val http = Http.scripted { request =>
      val _ = calls.updateAndGet(_ :+ request.url)
      Right(
        Response(
          Status(302),
          Vector(Header(Header.Name("Location"), Header.Value("https://elsewhere.test/planet.pmtiles"))),
          Content.utf8("")
        )
      )
    }
    val store = StorageBasemapStore.inMemory
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        BasemapServiceContract.sampler
      )
    val answer = service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply)
    assert(answer.left.toOption.exists(_.head match
      case _: Basemap.Problem.FetchRefused => true
      case _                               => false))
    assertEquals(calls.get(), Vector(Url("https://pmtiles.test/vector.pmtiles")))
    assertEquals(store.read(Basemap.Layer.Vector), Right(None))

  test("an oversized answer is refused before publishing a file"):
    val http =
      Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.ofVector(Vector.fill(1025)(1.toByte)))))
    val store = StorageBasemapStore.inMemory
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        BasemapServiceContract.sampler
      )
    assert(
      service
        .fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply)
        .left
        .toOption
        .exists(_.head match
          case HttpProblem.Oversized(_) => true
          case _                        => false)
    )
    assertEquals(store.read(Basemap.Layer.Vector), Right(None))

  test("a private resolved address is refused before downloading"):
    val calls = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(
      answer = request =>
        val _ = calls.updateAndGet(_ :+ request.url)
        Right(BasemapServiceContract.rangeResponse(request, archive))
      ,
      resolve = _ => Right(Vector(Address.of(Vector[Byte](127, 0, 0, 1))))
    )
    val store = StorageBasemapStore.inMemory
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        BasemapServiceContract.sampler
      )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply).isLeft)
    assertEquals(calls.get(), Vector.empty[Url])

  test("a changed ETag leaves the previous archive intact"):
    val calls = AtomicReference(0)
    val http = Http.scripted { request =>
      val count = calls.getAndUpdate(_ + 1)
      val tag = if count == 0 then Header.Value("\"first\"") else Header.Value("\"second\"")
      Right(
        BasemapServiceContract
          .rangeResponse(request, archive)
          .modify(_.headers)
          .using(
            _.map(header => if header.name == Header.Name("ETag") then header.modify(_.value).setTo(tag) else header)
          )
      )
    }
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(Basemap.Layer.Vector, archive), Right(()))
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        BasemapServiceContract.sampler
      )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply).isLeft)
    assertEquals(store.read(Basemap.Layer.Vector), Right(Some(archive)))

  test("a dry run reads the directories without downloading tile contents"):
    val requested = AtomicReference(Vector.empty[Request])
    val http = Http.scripted { request =>
      val _ = requested.updateAndGet(_ :+ request)
      Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val store = StorageBasemapStore.inMemory
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        BasemapServiceContract.sampler
      )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.DryRun).isRight)
    assertEquals(requested.get().size, 3)
    assertEquals(store.read(Basemap.Layer.Vector), Right(None))

  test("the configured maximum zoom excludes deeper tiles from the local extract"):
    val limited = site.modify(_.sources).using(_.map(_.modify(_.maximum).setTo(Some(PmTiles.Zoom.lifted(0)))))
    val store = StorageBasemapStore.inMemory
    val service = BasemapService(
      store,
      HttpBasemapFetch(
        BasemapServiceContract.recordedFetch(granted = true),
        grants,
        Response.Largest(1024L),
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        PmTiles.ByteCount(1024L)
      ),
      limited,
      BasemapServiceContract.sampler
    )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply).isRight)
    val metadata = store.metadata(Basemap.Layer.Vector)
    assertEquals(metadata.toOption.flatten.flatMap(_.header).map(_.maxZoom), Some(PmTiles.Zoom.lifted(0)))
    assertEquals(
      service
        .tile(
          Basemap.Layer.Vector.wire,
          PmTiles.Zoom.lifted(1),
          PmTiles.TileColumn.lifted(1L),
          PmTiles.TileRow.lifted(0L)
        )
        .map {
          case Basemap.TileAnswer.Empty(_)       => true
          case Basemap.TileAnswer.Found(_, _, _) => false
        },
      Right(true)
    )

  test("the configured bbox excludes tiles outside the requested region"):
    val limited = site.modify(_.bbox).setTo(Basemap.Status.Bbox.lifted("-170,-70,-100,-10"))
    val store = StorageBasemapStore.inMemory
    val service = BasemapService(
      store,
      HttpBasemapFetch(
        BasemapServiceContract.recordedFetch(granted = true),
        grants,
        Response.Largest(1024L),
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        PmTiles.ByteCount(1024L)
      ),
      limited,
      BasemapServiceContract.sampler
    )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply).isRight)
    assertEquals(
      store.metadata(Basemap.Layer.Vector).toOption.flatten.flatMap(_.header).map(_.addressedTiles),
      Some(PmTiles.Header.AddressedTiles.lifted(1L))
    )

  test("latest resolves the build placeholder before asking for ranges"):
    val urls = AtomicReference(Vector.empty[Url])
    val listing = Url("https://pmtiles.test/builds.json")
    val http = Http.scripted { request =>
      val _ = urls.updateAndGet(_ :+ request.url)
      if request.url == listing then
        Right(
          Response(
            Status(200),
            Vector.empty,
            Content.utf8("[{\"key\":\"20260101.pmtiles\"},{\"key\":\"20260102.pmtiles\"}]")
          )
        )
      else Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val configured = site
      .modify(_.sources)
      .using(
        _.map(source =>
          source
            .modify(_.url)
            .setTo(Url("https://pmtiles.test/{build}"))
            .modify(_.listing)
            .setTo(Some(BasemapService.Listing(listing, Basemap.Text.lifted("latest"))))
        )
      )
    val store = StorageBasemapStore.inMemory
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        configured,
        BasemapServiceContract.sampler
      )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply).isRight)
    assertEquals(urls.get().distinct, Vector(listing, Url("https://pmtiles.test/20260102.pmtiles")))

  test("the configured timeout reaches build listings, redirects, ranges and streamed parts"):
    val observed = AtomicReference(Vector.empty[Request])
    val listing = Url("https://pmtiles.test/builds.json")
    val release = Url("https://pmtiles.test/release.pmtiles")
    val target = Url("https://pmtiles.test/archive.pmtiles")
    val http = Http.scripted { request =>
      val _ = observed.updateAndGet(_ :+ request)
      if request.url == listing then
        Right(Response(Status(200), Vector.empty, Content.utf8("[{\"key\":\"release.pmtiles\"}]")))
      else if request.url == release then
        Right(
          Response(
            Status(302),
            Vector(Header(Header.Name("Location"), Header.Value("https://pmtiles.test/archive.pmtiles"))),
            Content.utf8("")
          )
        )
      else Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val source = site.sources.head
      .modify(_.url)
      .setTo(Url("https://pmtiles.test/{build}"))
      .modify(_.listing)
      .setTo(Some(BasemapService.Listing(listing, Basemap.Text("latest"))))
    val fetch = HttpBasemapFetch(
      http,
      grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L),
      timeout = Some(Client.Seconds(7L))
    )
    val store = StorageBasemapStore.inMemory
    assert(fetch.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    val requests = observed.get()
    assertEquals(requests.map(_.url).distinct, Vector(listing, release, target))
    assert(requests.forall(_.timeout.contains(Client.Seconds(7L))))
    assert(store.read(source.layer).toOption.flatten.isDefined)
    val header = PmTiles.parseHeader(archive.take(127)).toOption.getOrElse(fail("archive header"))
    val dataRange = Header.Value.lift.carried(
      Basemap.Text.lifted(
        s"bytes=${PmTiles.ByteOffset.rawOf(header.dataOffset)}-${PmTiles.ByteOffset.rawOf(header.dataOffset) + PmTiles.ByteCount.rawOf(header.dataLength) - 1L}"
      )
    )
    assert(
      requests.exists(request =>
        request.url == target && request.headers.contains(Header(Header.Name("Range"), dataRange))
      )
    )

  test("cancellation between ranges prevents publishing the staged archive"):
    val stage = SharedState(Basemap.Cancellation.State.Active)
    val count = AtomicReference(0)
    val cancellation = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State = stage.get()
    val http = Http.scripted { request =>
      if count.updateAndGet(_ + 1) == 3 then stage.set(Basemap.Cancellation.State.Cancelled)
      Right(BasemapServiceContract.rangeResponse(request, archive))
    }
    val store = StorageBasemapStore.inMemory
    val service =
      BasemapService(
        store,
        HttpBasemapFetch(
          http,
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        BasemapServiceContract.sampler
      )
    assert(service.fetchLayer(Basemap.Layer.Vector, Basemap.DryRun.Apply, cancellation).isLeft)
    assertEquals(count.get(), 3)
    assertEquals(store.read(Basemap.Layer.Vector), Right(None))

  test("a cancelled range fetch resumes completed chunks without replacing the old archive"):
    val original = PmTiles.parseHeader(archive).fold(problem => fail(problem.toString), identity)
    val entries = Vector(
      PmTiles
        .Entry(PmTiles.Entry.TileId(0L), PmTiles.ByteOffset(0L), PmTiles.Entry.Length(128), PmTiles.Entry.RunLength(1)),
      PmTiles.Entry(
        PmTiles.Entry.TileId(2L),
        PmTiles.ByteOffset(128L),
        PmTiles.Entry.Length(128),
        PmTiles.Entry.RunLength(1)
      )
    )
    val root = PmTiles.gzip(PmTiles.encodeDirectory(entries))
    val header = original
      .modify(_.rootLength)
      .setTo(PmTiles.ByteCount.lifted(root.length.toLong))
      .modify(_.dataOffset)
      .setTo(PmTiles.ByteOffset.lifted(127L + root.length.toLong))
      .modify(_.dataLength)
      .setTo(PmTiles.ByteCount(256L))
    val remote: Vector[Byte] =
      PmTiles.encodeHeader(header) ++ root ++ Vector.fill[Byte](128)(1) ++ Vector.fill[Byte](128)(2)
    val offset = PmTiles.ByteOffset.rawOf(header.dataOffset)
    val reads = AtomicReference(Vector.empty[Long])
    val cancelled = SharedState(Basemap.Cancellation.State.Active)
    val http = Http.scripted { request =>
      val start = request.headers
        .find(_.name == Header.Name("Range"))
        .flatMap(value =>
          Basemap.Text
            .rawOf(Basemap.Text.lift.carried(value.value))
            .stripPrefix("bytes=")
            .takeWhile(_ != '-')
            .toLongOption
        )
        .getOrElse(-1L)
      if start >= offset then
        val _ = reads.updateAndGet(_ :+ start)
        if reads.get().size == 2 then cancelled.set(Basemap.Cancellation.State.Cancelled)
      Right(BasemapServiceContract.rangeResponse(request, remote))
    }
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(Basemap.Layer.Vector, archive), Right(()))
    val provider = HttpBasemapFetch(
      http,
      grants,
      Response.Largest(128L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(17L)
    )
    val source = site.sources.head
    val cancellation = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State = cancelled.get()
    assert(provider.transfer(source, store, Basemap.DryRun.Apply, cancellation).isLeft)
    assertEquals(store.read(Basemap.Layer.Vector), Right(Some(archive)))
    assert(store.children(Key(".vector.part")).toOption.exists(_.nonEmpty))
    assert(provider.transfer(source, store, Basemap.DryRun.Apply, Basemap.Cancellation.never).isRight)
    assertEquals(reads.get().count(_ == offset), 1)
    assertEquals(store.children(Key(".vector.part")), Right(Vector.empty))
