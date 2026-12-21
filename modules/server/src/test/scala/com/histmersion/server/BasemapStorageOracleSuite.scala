package com.histmersion
package server

import api.data.storage.StorageOperations
import api.data.storage.StorageReport as WireReport
import api.kernel.operation.Command
import config.settings.Layers
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import util.basemap.Basemap
import util.data.backup.Backup
import util.data.diagnostics.DiagnosticsService
import util.data.registry.{Contribution, Registry}
import util.data.storage.{FileStorageReports, StorageBudgets, StorageCache, StorageControllers, StorageReports}
import util.http.Http
import util.runtime.{Graph, Live, Plan, Scope}
import util.settings.{Access, Roles}
import util.storage.{Content, Files, Key, Location, Root}
import util.storage.inspection.{Inspector, Measurement}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration

final class BasemapStorageOracleSuite extends FunSuite:
  private def resource(name: String): String =
    val input = getClass.getResourceAsStream(s"/oracle/basemap/$name")
    try String(input.readAllBytes(), UTF_8)
    finally input.close()

  private def field(json: Json, name: String): Option[Json] = json.asObject.flatMap(_(name))

  private def readAt(
      root: Root,
      registry: Registry = Composition.dataRegistry,
      volumes: Inspector.Volumes = TestComposition.volumes
  ): WireReport =
    val reports = FileStorageReports(
      registry,
      Vector(StorageReports.Target(Location.Basemap, root)),
      StorageReports.Discovery.none,
      Live.fixed(Measurement.Limits(Measurement.Entries(1000L), Measurement.Millis(60000L))),
      TestComposition.clock,
      volumes
    )
    controlled(reports).read()(using Granted.SettingsRead(Principal.Local))

  private def controlled(reports: StorageReports): StorageControllers = StorageControllers(
    reports,
    StorageCache(
      Live.fixed(StorageCache.Settings(ttl = Duration.ofSeconds(60), waiting = Duration.ZERO)),
      TestComposition.clock
    ),
    Live.fixed(
      StorageBudgets(
        cache = StorageCache.Settings(ttl = Duration.ofSeconds(60), waiting = Duration.ZERO),
        tables = DiagnosticsService.Limit(5),
        lowFree = StorageBudgets.LowFree(10000000000L)
      )
    ),
    Live.fixed(
      Backup.Settings(
        directory = Root("backups"),
        tools = Root("tools"),
        timeout = Duration.ofSeconds(60),
        waitForRequest = Duration.ofSeconds(60),
        keep = Backup.Keep(2),
        drain = Duration.ofSeconds(60)
      )
    )
  )

  private def written(files: Files^, key: Key, content: Content): Unit =
    val result = files.write(key, content)
    assertEquals(result, Right(()))

  test("the real storage report hints only below the configured free-disk threshold"):
    val result = Files.temporary(Location.Scratch) {
      val root = summon[Files].path(Key.Root)
      def report(free: Measurement.Bytes): WireReport = readAt(
        root,
        volumes = Inspector.Volumes.fixed(
          Measurement.Volume(Measurement.Volume.Id("fixture-disk"), Measurement.Bytes(1000000000000L), free)
        )
      )
      val low = report(Measurement.Bytes(9000000000L))
      assertEquals(low.volumes.map(_.freeBytes), Vector(WireReport.Entry.Bytes(9000000000L)))
      assertEquals(low.hints.size, 1)
      assert(low.hints.forall(_.shown.startsWith("Low disk space on fixture-disk: 9.0 GB free of 1.0 TB")))
      assert(WireReport.markdown(low).shown.contains("hint: Low disk space on fixture-disk"))
      val threshold = report(Measurement.Bytes(10000000000L))
      assertEquals(threshold.hints, Vector.empty)
      val high = report(Measurement.Bytes(100000000000L))
      assertEquals(high.volumes.map(_.freeBytes), Vector(WireReport.Entry.Bytes(100000000000L)))
      assertEquals(high.hints, Vector.empty)
      assert(!WireReport.markdown(high).shown.contains("Low disk space"))
    }
    result.fold(problems => fail(problems.toString), identity)

  test("the actual catalogue store and basemap cache declarations match the unchanged original projection"):
    val registry = Composition.dataRegistry
    val before = resource("master-data-registry.txt").linesIterator.toVector
    val catalogue = before.dropWhile(_ != "owner catalogue").takeWhile(!_.startsWith("owner media"))
    val expected = catalogue.filter(line =>
      line == "owner catalogue" || line.startsWith("  stores\t") ||
        line.contains("InStore(Basemap,")
    )
    val stores = registry.contributions.filter(_.owner.shown == "catalogue").flatMap(_.stores)
    val actual =
      if stores.isEmpty then Vector.empty
      else
        Vector("owner catalogue", "  stores\t" + stores.map(_.location.toString).mkString(",")) ++
          stores.flatMap(store =>
            store.caches.map(cache =>
              s"  cache\t${cache.name.shown}\t${cache.label.shown}\tInStore(${store.location.toString},${cache.key.shown})\tstale="
            )
          )
    assertNoDiff(actual.mkString("\n"), expected.mkString("\n"))

  test("the actual report retains every original missing-basemap field without creating its directory"):
    val result = Files.temporary(Location.Scratch) {
      val parent = summon[Files]
      val root = parent.path(Key("work-basemap"))
      val reports = FileStorageReports(
        Composition.dataRegistry,
        Vector(StorageReports.Target(Location.Basemap, root)),
        StorageReports.Discovery.none,
        Live.fixed(Measurement.Limits(Measurement.Entries(1000L), Measurement.Millis(60000L))),
        TestComposition.clock,
        TestComposition.volumes
      )
      val controllers = controlled(reports)
      val report = controllers.read()(using Granted.SettingsRead(Principal.Local))
      val entry = report.entries
        .find(_.key == WireReport.Entry.Key("basemap"))
        .getOrElse(fail("the basemap store is absent from the actual report"))
      assert(entry.volume.isDefined)
      assertEquals(report.problems, Vector.empty)
      assert(!parent.exists(Key("work-basemap")))
      val normalized = entry
        .modify(_.path)
        .setTo(Some(WireReport.Entry.Path("TMP/work-basemap")))
        .modify(_.volume)
        .setTo(Some(WireReport.Volume.Id("VOLUME")))
      val actual = readFromString[Json](writeToString(normalized))(using JsonCodec.jsonValueCodec)
      val original = readFromString[Json](resource("master-storage.txt"))(using JsonCodec.jsonValueCodec)
      val expected = field(original, "storage")
        .flatMap(field(_, "entries"))
        .flatMap(_.asArray)
        .flatMap(_.find(entry => field(entry, "key").flatMap(_.asString).contains("basemap")))
        .getOrElse(fail("no original basemap row"))
      val fields = actual.asObject.getOrElse(fail("the actual storage entry is not an object"))
      assertEquals(fields.keys.distinct.size, fields.size)
      assertEquals(Some(fields.toMap), expected.asObject.map(_.toMap))
    }
    result.fold(problems => fail(problems.toString), identity)

  test("reloading storage limits changes the next report without rebuilding its consumer"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      written(files, Basemap.Layer.Vector.archive, Content.utf8("0123456789"))
      val initial = Layers
        .of(
          "histmersion.storage { max-entries = 1000, max-millis = 60000 }",
          Layers.UserFile.none,
          Map.empty
        )
        .fold(problem => fail(problem.toString), identity)
      val capped = Layers
        .of(
          "histmersion.storage { max-entries = 0, max-millis = 60000 }",
          Layers.UserFile.none,
          Map.empty
        )
        .fold(problem => fail(problem.toString), identity)
      given Http = TestComposition.offline
      val graph = Graph[Layers, Http^{}](initial, TestComposition.clock)
      val limits = Composition.storageLimits(graph).fold(problems => fail(problems.toString), identity)
      val reports = FileStorageReports(
        Composition.dataRegistry,
        Vector(StorageReports.Target(Location.Basemap, files.path(Key.Root))),
        StorageReports.Discovery.none,
        limits,
        TestComposition.clock,
        TestComposition.volumes
      )
      val controllers = controlled(reports)
      given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
      val before = controllers.read()
      assertEquals(before.entries.map(_.bytes), Vector(Some(WireReport.Entry.Bytes(10L))))
      val reloaded = graph.reload(capped, Set(Plan.Key("histmersion.storage.max-entries")), Duration.ZERO)
      assertEquals(reloaded.map(_.rebuilt), Right(Vector(Plan.Name("storage.limits"))))
      assertEquals(controllers.read().entries.map(_.bytes), Vector(Some(WireReport.Entry.Bytes(10L))))
      controllers.invalidate()
      val after = controllers.read()
      assertEquals(after.entries.map(_.bytes), Vector(Some(WireReport.Entry.Bytes(0L))))
      assertEquals(after.entries.map(_.partial), Vector(WireReport.Entry.Partial(literal = true)))
      assert(after.problems.contains(WireReport.Problem.limited(WireReport.Entry.Key("basemap"))))
    }
    result.fold(problems => fail(problems.toString), identity)

  test("the original populated report counts archives, unfinished downloads and registered caches"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      written(files, Key("vector.pmtiles"), Content.utf8("v".repeat(2000)))
      written(files, Key(".terrain.part/0001"), Content.utf8("p".repeat(1000)))
      written(files, Key("vector-cache/tiles/3/0/0.mvt"), Content.utf8("m".repeat(3000)))
      val report = readAt(files.path(Key.Root))
      val entry = report.entries.headOption.getOrElse(fail("no populated basemap entry"))
      assertEquals(
        (entry.bytes, entry.files, entry.detail),
        (
          Some(WireReport.Entry.Bytes(6000L)),
          Some(WireReport.Entry.Files(3L)),
          Some(WireReport.Entry.Detail("vector 2.0 kB · terrain download unfinished 1.0 kB · map cache 3.0 kB"))
        )
      )
      assertEquals(report.problems, Vector.empty)
      written(files, Key("terrain-cache/tiles/0"), Content.utf8("t".repeat(10)))
      written(files, Key("sea-cache/tiles/0"), Content.utf8("s".repeat(20)))
      val all = readAt(files.path(Key.Root)).entries.headOption.getOrElse(fail("no cache detail"))
      assertEquals(all.bytes, Some(WireReport.Entry.Bytes(6030L)))
      assertEquals(
        all.detail,
        Some(
          WireReport.Entry.Detail(
            "vector 2.0 kB · terrain download unfinished 1.0 kB · relief cache 10 B · map cache 3.0 kB · sea-floor cache 20 B"
          )
        )
      )
    }
    result.fold(problems => fail(problems.toString), identity)

  test("a cache's registered label and holding drive the actual report"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      written(files, Key("vector-cache/payload"), Content.utf8("m".repeat(3000)))
      val original = Composition.dataRegistry.at(Location.Basemap).getOrElse(fail("no basemap definition"))
      val changed = Contribution.Store(
        original.location,
        original.name,
        original.label,
        original.group,
        original.shrink,
        Vector.empty,
        Vector(
          Contribution.Cache(
            Contribution.Cache.Name("custom"),
            Contribution.Cache.Label("custom map cache"),
            Basemap.Layer.Vector.cache
          )
        )
      )
      val registry = Registry
        .from(Vector(Contribution(Contribution.Owner("catalogue"), Vector(changed))))
        .getOrElse(fail("custom cache registration refused"))
      val entry = readAt(files.path(Key.Root), registry).entries.headOption.getOrElse(fail("no custom cache"))
      assertEquals(entry.detail, Some(WireReport.Entry.Detail("custom map cache 3.0 kB")))
    }
    result.fold(problems => fail(problems.toString), identity)

  test("REST, MCP and the CLI catalogue use the real report and refuse a caller without settings-read"):
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      written(files, Key("vector-cache/payload"), Content.utf8("m".repeat(3000)))
      val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no loopback network"))
      val targets = Vector(StorageReports.Target(Location.Basemap, files.path(Key.Root)))
      val composition = TestComposition(
        LibraryOracleServer.bundled,
        Vector(loopback),
        TestComposition.owner,
        dataRoots = targets
      ).composition
      val restricted = TestComposition(
        LibraryOracleServer.bundled,
        Vector(loopback),
        Roles.Name("anonymous"),
        dataRoots = targets
      ).composition
      val options = composition.options
      val endpoints = composition.served.toList
      val restrictedOptions = restricted.options
      val restrictedEndpoints = restricted.served.toList
      Scope.supervised {
        val binding = summon[Scope].lending(
          NettySyncServer(options)
            .host("127.0.0.1")
            .port(0)
            .addEndpoints(endpoints)
            .start()
        )
        val deniedBinding = summon[Scope].lending(
          NettySyncServer(restrictedOptions)
            .host("127.0.0.1")
            .port(0)
            .addEndpoints(restrictedEndpoints)
            .start()
        )
        val backend = DefaultSyncBackend()
        try
          val rest = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/data/storage").send(backend)
          assertEquals(rest.code.code, 200)
          val report = readFromString[WireReport](rest.body.fold(identity, identity))
          val basemap = report.entries.find(_.key == WireReport.Entry.Key("basemap"))
          assertEquals(basemap.flatMap(_.bytes), Some(WireReport.Entry.Bytes(3000L)))
          assertEquals(basemap.flatMap(_.detail), Some(WireReport.Entry.Detail("map cache 3.0 kB")))
          assert(report.problems.isEmpty)
          assert(report.volumes.nonEmpty)
          val commands = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/commands").send(backend)
          assertEquals(commands.code.code, 200)
          val listing = readFromString[Command.Listing](commands.body.fold(identity, identity))
          val command = listing.commands
            .find(_.words.map(_.shown) == Vector("data", "storage"))
            .getOrElse(fail("no storage CLI command"))
          assertEquals(command.permission.shown, "settings.read")
          assertEquals(command.path.map(_.text.shown), Vector("api", "data", "storage"))
          assertEquals(command.method, Command.Method.Get)
          val call =
            """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"data_storage","arguments":{}}}"""
          val mcp = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(call)
            .send(backend)
          assertEquals(mcp.code.code, 200)
          val answer = readFromString[Json](mcp.body.fold(identity, identity))(using JsonCodec.jsonValueCodec)
          val text = field(answer, "result")
            .flatMap(field(_, "content"))
            .flatMap(_.asArray)
            .flatMap(_.headOption)
            .flatMap(field(_, "text"))
            .flatMap(_.asString)
            .getOrElse(fail("no MCP storage text"))
          val rows = StorageOperations
            .markdown(
              StorageOperations.Read,
              (),
              report
                .modify(_.volumes)
                .setTo(Vector.empty)
                .modify(_.hints)
                .setTo(Vector.empty)
                .modify(_.problems)
                .setTo(Vector.empty)
            )
            .shown
          assert(text.startsWith(rows))
          assert(text.contains("## Volumes"))
          assert(text.contains(" free of "))
          val denied = basicRequest.get(uri"http://127.0.0.1:${deniedBinding.port}/api/data/storage").send(backend)
          assertEquals(denied.code.code, 403)
          val deniedCall = basicRequest
            .post(uri"http://127.0.0.1:${deniedBinding.port}/mcp")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(call)
            .send(backend)
          assert(deniedCall.body.fold(identity, identity).contains("Unknown tool: data_storage"))
        finally backend.close()
      }
    }
    result.fold(problems => fail(problems.toString), identity)
