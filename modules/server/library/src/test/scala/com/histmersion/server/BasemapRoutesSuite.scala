package com.histmersion
package server

import api.jobs.JobsOperations
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import operations.registry.Tool
import util.basemap.{Basemap, BasemapService, HttpBasemapFetch, PmTiles, StorageBasemapStore}
import util.http.{Header, Http, Request, Response, Status, Url}
import util.jobs.{Job, JobsControllers, JobsHandlers}
import util.plugins.Grants
import util.runtime.Response as StreamResponse
import util.runtime.Scope
import util.settings.Access
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.sconfigderivation.ConfigReader
import munit.FunSuite
import org.ekrich.config.ConfigValueFactory
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.model.HeaderNames
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicBoolean

final class BasemapRoutesSuite extends FunSuite:
  private def drain(composition: LibraryComposition): Unit =
    val outcome = composition.basemapRunner.drain()
    assertEquals(outcome, Right(()))

  private val reference =
    """histmersion {
      |  server {
      |    # The port.
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |}
      |""".stripMargin

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private val archive: Vector[Byte] =
    val stream = getClass.getClassLoader.getResourceAsStream("oracle/basemap/vector.pmtiles")
    try stream.readAllBytes().toVector
    finally stream.close()

  private def recordedHttp(armed: AtomicBoolean, entered: CountDownLatch, release: CountDownLatch): Http =
    Http.scripted { (request: Request) =>
      if armed.compareAndSet(true, false) then
        entered.countDown()
        val released = release.await(10L, TimeUnit.SECONDS)
        assert(released)
      val range = request.headers.find(_.name == Header.Name("Range")).map(_.value.shown)
      val offsets = range.flatMap(_.stripPrefix("bytes=").split('-').toVector match
        case Vector(start, end) => for low <- start.toIntOption; high <- end.toIntOption yield (low, high)
        case _                  => None)
      offsets match
        case Some((start, end)) =>
          Right(
            Response(
              Status(206),
              Vector(
                Header(
                  Header.Name("Content-Range"),
                  Header.Value.lift
                    .carried(ServerText.lifted(s"bytes ${start.toString}-${end.toString}/${archive.length.toString}"))
                ),
                Header(Header.Name("ETag"), Header.Value("\"recorded\""))
              ),
              Content.ofVector(archive.slice(start, end + 1))
            )
          )
        case None => Right(Response(Status(200), Vector.empty, Content.ofVector(archive)))
    }

  private val grants: Grants = Grants(
    hosts = Vector(Url.Host("pmtiles.test")),
    roots = Vector.empty,
    tools = Vector.empty,
    extensions = Vector.empty
  )

  private def basemapSite: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir("target/server-tests/basemap-oracle"),
    bbox = Basemap.Status.Bbox("world"),
    fetchCommand = Basemap.Status.FetchCommand("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds(86400),
    language = Basemap.Language("en"),
    sources = Vector(
      BasemapService.LayerSource(
        Basemap.Layer.Vector,
        Url("https://pmtiles.test/vector.pmtiles"),
        Basemap.Text("test attribution")
      )
    )
  )

  test(
    "a basemap fetch writes an archive that serves the upstream's tiles; status, remove, cancel, pause and resume over HTTP"
  ):
    val site = basemapSite
    Scope.supervised {
      val root = ConfigReader[Root]
        .from(ConfigValueFactory.fromAnyRef("target/server-tests/basemap-oracle"))
        .fold(error => fail(error.toString), identity)
      val files = Files
        .mount(Location.Basemap, root)
        .fold(problems => fail(problems.toString), identity)
      files
        .list(Key.Root)
        .fold(problems => fail(problems.toString), identity)
        .foreach(key =>
          val _ = files.delete(key)
        )
      val store = StorageBasemapStore(files)
      val armed = AtomicBoolean(false)
      val entered = CountDownLatch(1)
      val release = CountDownLatch(1)
      val basemap = BasemapService(
        store,
        HttpBasemapFetch(
          recordedHttp(armed, entered = entered, release = release),
          grants,
          Response.Largest(1024L),
          Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
          PmTiles.ByteCount(1024L)
        ),
        site,
        TestLibraryDefaults.terrainSampler
      )
      val composition =
        TestLibraryComposition.Boot(reference, Vector(loopback), TestLibraryDefaults.owner).composition(basemap, site)
      val basemapKinds: Job.Kinds[?]^ =
        new Job.Kinds(Vector(composition.media.catalogue.agents.runs.util.basemapRunner), Vector.empty)
      val jobsHandlers = new JobsHandlers(
        new JobsControllers(
          composition.jobs,
          basemapKinds,
          composition.jobLimits,
          TestLibraryDefaults.clock
        ),
        composition.authorizer
      )
      val endpoints = composition
        .servedWith(
          rest = composition.endpoints ++
            composition.admitted[JobsOperations](JobsOperations, jobsHandlers)(using
              StreamResponse.Transport.unavailable
            ),
          offered = composition.tools ++
            composition.registry.tools[JobsOperations](JobsOperations, Tool.Rendering.of(JobsOperations)),
          pages = Vector.empty
        )
        .toList
      val binding = summon[Scope].lending(
        NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start()
      )
      val backend = DefaultSyncBackend()
      try
        def host = uri"http://127.0.0.1:${binding.port}"
        def get(path: String*) = basicRequest.get(host.addPath(("api" +: path).toSeq)).send(backend)

        val before = get("basemap")
        assertEquals(before.code.code, 200)
        assert(before.body.fold(identity, identity).contains("\"available\":false"), before.body)

        val fetched = basicRequest
          .post(host.addPath("api", "basemap", "fetch").addParam("layer", "vector"))
          .send(backend)
        assertEquals(fetched.code.code, 200)
        assert(fetched.body.fold(identity, identity).contains("\"kind\":\"basemap-fetch\""), fetched.body)

        drain(composition)

        val after = get("basemap")
        assertEquals(after.code.code, 200)
        val status = after.body.fold(identity, identity)
        assert(status.contains("\"available\":true"), status)
        assert(status.contains("\"present\":true"), status)
        assert(status.contains("\"tiles\":2"), status)
        assert(status.contains("\"version\":\""), status)
        assert(status.contains("\"dir\":\"Basemap\""), status)
        assert(!status.contains("basemap-oracle"), status)

        val tile00 = get("basemap", "vector", "0", "0", "0")
        assertEquals(tile00.code.code, 200)
        assert(tile00.body.fold(identity, identity) == "\u0001\u0002\u0003\u0004", tile00.body)
        assert(tile00.headers(HeaderNames.ContentType).head == "application/vnd.mapbox-vector-tile", tile00.headers)
        assert(tile00.headers(HeaderNames.CacheControl).head == "public, max-age=86400", tile00.headers)
        assert(tile00.headers(HeaderNames.ContentEncoding).isEmpty, tile00.headers)

        val tile10 = get("basemap", "vector", "1", "1", "0")
        assertEquals(tile10.code.code, 200)
        assert(tile10.body.fold(identity, identity) == "\u0005\u0006\u0007", tile10.body)

        val missing = get("basemap", "vector", "0", "1", "1")
        assertEquals(missing.code.code, 204)
        assert(missing.body.fold(identity, identity).isEmpty, missing.body)

        val unknown = get("basemap", "nope", "0", "0", "0")
        assertEquals(unknown.code.code, 404)

        val stored = files.list(Key.Root).fold(problems => fail(problems.toString), identity)
        assert(stored.map(_.shown) == Vector("vector.pmtiles"), stored)
        val written = files.read(Key("vector.pmtiles")).fold(problems => fail(problems.toString), identity)
        val firstArchive = written.toBytes.toVector
        assertEquals(ByteFixture.text(firstArchive.take(7)), "PMTiles")

        val removed = basicRequest
          .delete(host.addPath("api", "basemap").addParam("layer", "vector"))
          .send(backend)
        assertEquals(removed.code.code, 200)
        assert(removed.body.fold(identity, identity).contains("\"removed\":[\"Basemap/vector.pmtiles\"]"), removed.body)
        assert(
          files.list(Key.Root).fold(problems => fail(problems.toString), identity).isEmpty,
          "the cache dir is not empty after remove"
        )
        assertEquals(get("basemap", "vector", "0", "0", "0").code.code, 404)
        for throughMcp <- Vector(false, true) do
          val queued =
            basicRequest.post(host.addPath("api", "basemap", "fetch").addParam("layer", "vector")).send(backend)
          assertEquals(queued.code.code, 200)
          val id = readFromString[Json](queued.body.fold(identity, identity)).asObject
            .flatMap(_("id"))
            .flatMap(_.asString)
            .getOrElse(fail("the queued job has no id"))
          val premature = basicRequest.post(host.addPath("api", "jobs", id, "pause")).send(backend)
          assertEquals(premature.code.code, 409)
          assert(premature.body.fold(identity, identity).contains("NotStarted"))
          val cancelled = if throughMcp then
            basicRequest
              .post(host.addPath("mcp"))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/event-stream")
              .body(
                s"""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"job_cancel","arguments":{"id":"$id"}}}"""
              )
              .send(backend)
          else basicRequest.post(host.addPath("api", "jobs", id, "cancel")).send(backend)
          assertEquals(cancelled.code.code, 200)
          assert(cancelled.body.fold(identity, identity).contains("cancelled"))
          assert(get("jobs", id).body.fold(identity, identity).contains("\"status\":\"cancelled\""))
          drain(composition)
          assert(files.list(Key.Root).fold(problems => fail(problems.toString), identity).isEmpty)
          val ended = basicRequest.post(host.addPath("api", "jobs", id, "resume")).send(backend)
          assertEquals(ended.code.code, 409)
          assert(ended.body.fold(identity, identity).contains("Ended"))
        val resumable =
          basicRequest.post(host.addPath("api", "basemap", "fetch").addParam("layer", "vector")).send(backend)
        assertEquals(resumable.code.code, 200)
        val resumableId = readFromString[Json](resumable.body.fold(identity, identity)).asObject
          .flatMap(_("id"))
          .flatMap(_.asString)
          .getOrElse(fail("the resumable job has no id"))
        armed.set(true)
        val worker = Scope.fork(drain(composition))
        try
          val workerEntered = entered.await(10L, TimeUnit.SECONDS)
          assert(workerEntered)
          val pausing = basicRequest.post(host.addPath("api", "jobs", resumableId, "pause")).send(backend)
          assertEquals(pausing.code.code, 200)
          assert(pausing.body.fold(identity, identity).contains("\"status\":\"running\""))
          val tooEarly = basicRequest.post(host.addPath("api", "jobs", resumableId, "resume")).send(backend)
          assertEquals(tooEarly.code.code, 409)
          assert(tooEarly.body.fold(identity, identity).contains("NotPaused"))
        finally release.countDown()
        worker.join()
        assert(get("jobs", resumableId).body.fold(identity, identity).contains("\"status\":\"paused\""))
        assert(
          files.list(Key.Root).fold(problems => fail(problems.toString), identity).forall(_ != Key("vector.pmtiles"))
        )
        val resumed = basicRequest
          .post(host.addPath("mcp"))
          .header("Content-Type", "application/json")
          .header("Accept", "application/json, text/event-stream")
          .body(
            s"""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"job_resume","arguments":{"id":"$resumableId"}}}"""
          )
          .send(backend)
        assertEquals(resumed.code.code, 200)
        assert(resumed.body.fold(identity, identity).contains("running"))
        drain(composition)
        assert(get("jobs", resumableId).body.fold(identity, identity).contains("\"status\":\"done\""))
        val resumedArchive = files.read(Key("vector.pmtiles")).fold(problems => fail(problems.toString), identity)
        assert(
          resumedArchive.toBytes.toVector == firstArchive,
          "a resumed fetch writes what an uninterrupted one wrote"
        )
        assertEquals(get("basemap", "vector", "1", "1", "0").body.fold(identity, identity), "\u0005\u0006\u0007")
      finally backend.close()
    }
