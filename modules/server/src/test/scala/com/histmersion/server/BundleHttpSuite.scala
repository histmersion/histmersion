package com.histmersion
package server

import api.data.exchange.BundleOperations
import config.data.BundlesConfig
import config.settings.Layers
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.data.exchange.{Bundle, BundleEncoding, BundleService, Entry, ManifestEncoding, StoredBundles}
import util.data.registry.Contribution
import util.database.Schema
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Live, Plan, Response, Scope}
import util.settings.Access
import util.storage.{Files, Key, Location}

import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration

import scala.caps.SharedCapability

final class BundleHttpSuite extends FunSuite:
  final private class Site(val composition: Composition^, val files: Files) extends SharedCapability
  private def source: Bundle.Source = new Bundle.Source:
    def entries: Vector[(Contribution.Owner, Entry)] = DataComposition.dataRegistry.carried
    def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
      val _ = scope
      Right(
        Bundle.Metadata(
          Schema.Version("116"),
          Bundle.Instance(TestComposition.origin, None),
          None,
          Bundle.Reference(
            places = Bundle.Reference.Count(0),
            placesDigest = None,
            periods = Bundle.Reference.Count(0),
            periodsDigest = None
          )
        )
      )
    def page(
        entry: Entry.Name,
        scope: Bundle.Scope,
        after: Option[Bundle.Cursor],
        size: Bundle.PageSize
    ): Either[Problems, Bundle.Page] =
      val _ = (entry, scope, after, size)
      Right(Bundle.Page(Vector.empty, None))
    def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
      val _ = (payload, line)
      Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
    def consistent(scope: Bundle.Scope, metadata: Bundle.Metadata, files: Vector[Bundle.File]): Either[Problems, Unit] =
      val _ = (scope, metadata, files)
      Right(())
    def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
      val _ = work
      Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256)))

  test("bundle imports share dry runs across streamed HTTP, kept requests and MCP"):
    val layers = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val settings = BundlesConfig.read(layers.resolved).fold(problem => fail(problem.toString), identity)
    val backups = TestComposition.backups
    val defaults = TestComposition.bundles(layers.resolved, backups)
    val files = Files.inMemory(Location.Bundles)
    val archives =
      StoredBundles(
        files,
        source,
        settings,
        Schema.Version("116"),
        BundleEncoding.withManifests(ManifestEncoding()),
        TestComposition.clock
      )
    val wiring = BundleWiring(
      BundleService.InMemory(archives, backups.permit),
      defaults.origins,
      Live.fixed(settings),
      backups.permit,
      defaults.planning,
      defaults.imports,
      defaults.applying
    )
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback"))
    val composition = TestComposition(
      LibraryOracleServer.bundled,
      Vector(loopback),
      TestComposition.owner,
      backupWiring = Some(backups),
      bundleWiring = Some(wiring)
    ).composition
    assertEquals(
      composition.tools.filter(_.name.shown.startsWith("bundle_")).map(_.name.shown),
      Vector("bundle_import")
    )
    assert(composition.bundleHandlers.answer(BundleOperations.Instance, (), Principal.Anonymous).isLeft)
    val site = Site(composition, files)
    Scope.supervisedWith(site) {
      val composition = site.composition
      val files = site.files
      val endpoints = composition.served(using Response.Transport.within(summon[Scope]))
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(endpoints.toList).start()
      )
      val client = DefaultSyncBackend()
      try
        val keptBeforeStreaming = files.list(Key.Root)
        val streamed = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bundle")
          .response(asByteArrayAlways)
          .send(client)
        assertEquals(streamed.code.code, 200)
        assert(streamed.contentType.exists(_.contains("application/gzip")))
        assert(streamed.header("Content-Disposition").exists(_.contains(".hmx")))
        val streamedVerified = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bundle/verify")
          .contentType("application/octet-stream")
          .body(streamed.body)
          .send(client)
        assertEquals(streamedVerified.code.code, 200, streamedVerified.body.merge)
        assertEquals(DataOracle.field(DataOracle.json(streamedVerified.body.merge), "ok").asBoolean, Some(true))
        assertEquals(files.list(Key.Root), keptBeforeStreaming)
        val created = basicRequest.post(uri"http://127.0.0.1:${binding.port}/api/bundle/stage").send(client)
        assertEquals(created.code.code, 200, created.body.merge)
        val digest = DataOracle.text(DataOracle.json(created.body.merge), "sha256")
        val download = basicRequest
          .get(uri"http://127.0.0.1:${binding.port}/api/bundles/$digest")
          .response(asByteArrayAlways)
          .send(client)
        assertEquals(download.code.code, 200)
        assert(download.contentType.exists(_.contains("application/gzip")))
        assert(download.header("Content-Disposition").exists(_.contains(".hmx")))
        val verified = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bundle/verify")
          .contentType("application/octet-stream")
          .body(download.body)
          .send(client)
        assertEquals(verified.code.code, 200, verified.body.merge)
        assertEquals(DataOracle.field(DataOracle.json(verified.body.merge), "ok").asBoolean, Some(true))
        val uploaded = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bundle/upload")
          .contentType("application/octet-stream")
          .body(download.body)
          .send(client)
        assertEquals(uploaded.code.code, 200, uploaded.body.merge)
        assertEquals(DataOracle.text(DataOracle.json(uploaded.body.merge), "sha256"), digest)
        val preview = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bundle/import?dryRun=true")
          .contentType("application/octet-stream")
          .body(download.body)
          .send(client)
        assertEquals(preview.code.code, 200, preview.body.merge)
        val previewed = DataOracle.json(preview.body.merge)
        assertEquals(DataOracle.field(previewed, "dryRun").asBoolean, Some(true))
        assertEquals(DataOracle.field(previewed, "applied").asBoolean, Some(false))
        val keptPreview = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/merge/import")
          .contentType("application/json")
          .body(s"""{"bundle":"$digest","dryRun":true}""")
          .send(client)
        assertEquals(keptPreview.code.code, 200, keptPreview.body.merge)
        assertEquals(DataOracle.json(keptPreview.body.merge), previewed)
        val mcp = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/mcp")
          .contentType("application/json")
          .header("Accept", "application/json, text/event-stream")
          .body(
            s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"bundle_import","arguments":{"body":{"bundle":"$digest","dryRun":true}}}}"""
          )
          .send(client)
        assertEquals(mcp.code.code, 200, mcp.body.merge)
        assert(!mcp.body.merge.contains("\"isError\":true"), mcp.body.merge)
        assert(mcp.body.merge.contains("Bundle import"), mcp.body.merge)
        val imported = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bundle/import")
          .contentType("application/octet-stream")
          .body(download.body)
          .send(client)
        assertEquals(imported.code.code, 200, imported.body.merge)
        assertEquals(DataOracle.field(DataOracle.json(imported.body.merge), "applied").asBoolean, Some(true))
        val before = files.list(Key.Root)
        val refused =
          basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/bundle/upload")
            .body(Array(1.toByte, 2.toByte, 3.toByte))
            .contentType("application/octet-stream")
            .send(client)
        assertEquals(refused.code.code, 403, refused.body.merge)
        assert(refused.body.merge.contains("InvalidCompression"))
        assertEquals(files.list(Key.Root), before)
        val get = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/bundle").send(client)
        assert(Set(404, 405).contains(get.code.code))
        assertEquals(files.list(Key.Root), before)
        val labelled = basicRequest
          .put(uri"http://127.0.0.1:${binding.port}/api/instance")
          .contentType("application/json")
          .body("{\"expected\":null,\"label\":\"work\"}")
          .send(client)
        assertEquals(labelled.code.code, 200, labelled.body.merge)
        val stale = basicRequest
          .put(uri"http://127.0.0.1:${binding.port}/api/instance")
          .contentType("application/json")
          .body("{\"expected\":null,\"label\":\"other\"}")
          .send(client)
        assertEquals(stale.code.code, 409)
        val unknown = basicRequest
          .put(uri"http://127.0.0.1:${binding.port}/api/instance")
          .contentType("application/json")
          .body("{\"expected\":\"work\",\"label\":null,\"extra\":true}")
          .send(client)
        assertEquals(unknown.code.code, 400)
        assert(unknown.body.merge.contains("extra"))
        val current = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/instance").send(client)
        assertEquals(DataOracle.text(DataOracle.json(current.body.merge), "label"), "work")
        val createdAt = DataOracle.text(DataOracle.json(current.body.merge), "createdAt")
        assert(createdAt.matches("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z"""), current.body.merge)
        assertEquals(DataOracle.text(DataOracle.json(labelled.body.merge), "createdAt"), createdAt)
      finally client.close()
    }

  test("bundle limits rebuild from live settings and reject a zero stream chunk"):
    given Http = TestComposition.offline
    val before = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
    val settings = BundleWiring.nodes(graph).fold(problems => fail(problems.toString), identity)
    val after = before
      .withUserText("histmersion.bundles { chunk-bytes = 31, record-bytes = 127, page-size = 1 }")
      .fold(problem => fail(problem.toString), identity)
    assert(graph.reload(after, Set(Plan.Key("histmersion.bundles")), Duration.ZERO).isRight)
    assertEquals(settings.current.chunk, Bundle.Chunk(31))
    assertEquals(settings.current.record, Bundle.Bytes(127L))
    val invalid =
      before.withUserText("histmersion.bundles.chunk-bytes = 0").fold(problem => fail(problem.toString), identity)
    assert(BundlesConfig.read(invalid.resolved).isLeft)
