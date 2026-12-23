package com.histmersion
package server

import api.data.backup.Backup as WireBackup
import api.data.maintenance.{Maintenance as WireMaintenance, MaintenanceOperations}
import api.jobs.JobInfo
import config.settings.Layers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.checks.Check
import kernel.boundary.text.Show.shown
import util.data.storage.StorageCache
import util.database.{Instance, TestDatabase}
import util.http.Http
import util.jobs.{Job, JobsControllers}
import util.jobs.verified.Stage
import util.runtime.{Graph, Plan, Scope}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration

final class MaintenanceWiringSuite extends FunSuite:
  test("malformed stored maintenance detail is a named problem and remains unchanged"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val detail = Job.Detail("{\"vacuum\":{\"analyze\":true,\"tables\":[1]}}")
    val job = composition.jobs
      .create(Job.Kind("vacuum"), Creator.Manual(Creator.Part.Unrecorded), Some(detail))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      composition.jobsControllers.show(JobsControllers.info(job).id).left.toOption.map(_.head),
      Some(Job.Problem.MalformedDetail(job.id))
    )
    assertEquals(composition.jobs.find(job.id).map(_.detail), Right(Some(detail)))

  test("a restore's recovery drops the composition's cached storage figures"):
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    composition.storageControllers.refresh()
    assert(composition.storageCache.peek() != StorageCache.Read.Cold, "the storage figures are measured and kept")
    val problems = TestDatabase.scratch("maintenance_recovery") { settings =>
      TestDatabase.opened(settings, Instance.Holder("maintenance-recovery")) { database =>
        database.exclusively(Duration.ZERO)(composition.maintenanceRecovery.invalidate())
      }
    }
    assertEquals(problems.map(_.size), Right(0))
    assertEquals(composition.storageCache.peek(), StorageCache.Read.Cold)

  test("maintenance settings reload normalized tables and the reindex budget"):
    given Http = TestComposition.offline
    val before = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
    val nodes = MaintenanceWiring.nodes(graph).fold(problems => fail(problems.toString), identity)
    val after = before
      .withUserText("""histmersion.maintenance.vacuum-tables = " SOURCES,findings,sources "
      histmersion.limits.reindex-chars = 7""")
      .fold(problems => fail(problems.toString), identity)
    assert(
      graph
        .reload(
          after,
          Set(Plan.Key("histmersion.maintenance"), Plan.Key("histmersion.limits.reindex-chars")),
          Duration.ZERO
        )
        .isRight
    )
    assertEquals(nodes.maintenance.current.tables.map(_.shown), Vector("sources", "findings"))
    assertEquals(nodes.budget.current, Check.Budget(7L))

  test("REST, MCP and CLI expose permitted maintenance workflows and execute a vacuum job"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("loopback"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    assert(composition.tools.exists(_.name.shown == "vacuum"))
    assert(composition.tools.exists(_.name.shown == "maintenance_status"))
    assert(!composition.tools.exists(_.name.shown == "restore"))
    assert(!composition.tools.exists(_.name.shown == "reindex"))
    assert(composition.listing.commands.exists(_.words.map(_.shown) == Vector("restore")))
    assert(composition.maintenanceHandlers.answer(MaintenanceOperations.Status, (), Principal.Anonymous).isLeft)
    assert(
      composition.maintenanceHandlers
        .answer(
          MaintenanceOperations.Restore,
          WireMaintenance.Restore(WireBackup.File("fixture.dump"), None),
          Principal.Anonymous
        )
        .isLeft
    )
    assert(
      composition.maintenanceHandlers.answer(MaintenanceOperations.Reindex, (None, None), Principal.Anonymous).isLeft
    )
    assert(
      composition.maintenanceHandlers
        .answer(MaintenanceOperations.Vacuum, WireMaintenance.Vacuum(None, None), Principal.Anonymous)
        .isLeft
    )
    Scope.supervisedWith(composition) {
      val _ = Scope.fork(composition.vacuumJobs.run())
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try
        val status = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/maintenance/status").send(client)
        assertEquals(status.code.code, 200)
        assertEquals(status.body, Right("{\"active\":null}"))
        val reindex = basicRequest.post(uri"http://127.0.0.1:${binding.port}/api/reindex?limit=1").send(client)
        assertEquals(reindex.code.code, 200)
        assertEquals(
          DataOracle.field(DataOracle.json(reindex.body.merge), "sources").asNumber.flatMap(_.toInt),
          Some(0)
        )
        val vacuum = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/maintenance/vacuum")
          .contentType("application/json")
          .body("{\"analyze\":true,\"tables\":[\" SOURCES,sources \"]}")
          .send(client)
        assertEquals(vacuum.code.code, 200, vacuum.body.merge)
        assertEquals(DataOracle.text(DataOracle.json(vacuum.body.merge), "kind"), "vacuum")
        val started = readFromString[JobInfo](vacuum.body.merge)
        val written: Job.Written = Job.Written.lift.carried(started.id)
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos
        var current = composition.jobs.findWritten(written).fold(problems => fail(problems.toString), identity)
        while (!Stage.isTerminal(current.stage) || composition.backups.permit.active.nonEmpty) &&
          System.nanoTime() < deadline
        do
          Scope.sleep(Duration.ofMillis(5))
          current = composition.jobs.findWritten(written).fold(problems => fail(problems.toString), identity)
        assert(Stage.same(one = current.stage, other = Stage.Done), current.toString)
        assertEquals(composition.backups.permit.active, None)
        val invalid = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/restore")
          .contentType("application/json")
          .body("{\"file\":\"../outside.dump\",\"force\":true}")
          .send(client)
        assertEquals(invalid.code.code, 400)
        assert(invalid.body.merge.contains("InvalidFile"))
        assertEquals(composition.backups.permit.active, None)
      finally client.close()
    }
