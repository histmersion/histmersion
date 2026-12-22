package com.histmersion
package server

import config.settings.Layers
import domain.automation.agents.Lease
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.data.backup.Backup
import util.data.maintenance.Maintenance
import util.database.{Database, Instance, TestDatabase, Writes}
import util.http.Http
import util.jobs.RunJobs
import util.runtime.{Graph, Scope}
import util.storage.{Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import java.time.Duration

final class RunRestoreSuite extends FunSuite:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("Q3: a real restore stops owned processes and dispatches the restored queue under a fresh owner"):
    TestDatabase.scratchQuery("m9_run_restore_source") { sourceSettings =>
      TestDatabase.scratchQuery("m9_run_restore_target") { targetSettings =>
        TestDatabase.opened(sourceSettings, Instance.Holder("run-restore-source")) { source =>
          TestDatabase.opened(targetSettings, Instance.Holder("run-restore-target")) { target =>
            val _ = value(source.migrate())
            val _ = value(target.migrate())
            val clock = LeaseServiceContract.moving
            val sourceStorage = RunStorage.postgres(
              source.transactor,
              clock,
              RunServiceContract.ids(clock),
              documents = RunServiceContract.documents
            )
            val oldHolder = value(
              sourceStorage.leases.takeOver(
                Lease.Name.agents,
                Lease.Owner("backup:1"),
                Lease.Ttl(30L)
              )
            )
            val restored = value(
              sourceStorage.runs.start(
                oldHolder,
                RunSupervisorFixture.request(RunJobs.Target("replacement"))
              )
            )
            value(Files.temporary(Location.Backups) {
              val files = summon[Files]
              given Http = TestComposition.offline
              val layers = Layers
                .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
                .flatMap(
                  _.withUserText(
                    s"histmersion.backups.dir = ${writeToString(files.path(Key.Root).shown)}\nhistmersion.backups.pg-bin-dir = \"\""
                  )
                )
                .fold(problems => fail(problems.toString), identity)
              val graph = Graph[Layers, Http^{}](layers, clock)
              val backupSettings = value(BackupWiring.nodes(graph))
              val maintenanceSettings = value(MaintenanceWiring.nodes(graph))
              val backups = BackupWiring.live(backupSettings, sourceSettings, PostgresFixture.searchPath, clock)
              given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
              val archive = value(backups.service.create(Backup.Time.now(clock), Backup.Keep(2)))
              target.queryAccess { reader =>
                value(target.holding {
                  val storage = RunStorage.postgres(
                    target.transactor,
                    clock,
                    RunServiceContract.ids(clock),
                    documents = RunServiceContract.documents
                  )
                  val context = RunSupervisorFixture(storage.runs, storage.leases, storage.journal, clock)
                  val maintenance = MaintenanceWiring.live(
                    maintenanceSettings,
                    backups,
                    target,
                    targetSettings,
                    reader,
                    summon[Database.Held],
                    PostgresFixture.searchPath,
                    clock
                  )
                  val owners = new Maintenance.Owners:
                    def guarded(using ReadTx): Either[Problems, Maintenance.Rows] =
                      Right(Maintenance.Rows.counted(Vector.empty))
                    def reindex(slice: Maintenance.Slice, creator: Creator)(using
                        Granted.SettingsWrite
                    ): Either[Problems, Maintenance.Reindexed] =
                      val _ = (slice, creator)
                      Right(
                        Maintenance.Reindexed(
                          Maintenance.Reindexed.Sources(0),
                          Maintenance.Reindexed.Chunks(0),
                          None,
                          Maintenance.Reindexed.Sources(0)
                        )
                      )
                  val recovery = new Maintenance.Recovery:
                    def invalidate()(using Writes.Quiet): Vector[Problems] = Vector.empty
                    def reconcile(transactor: Transactor, creator: Creator)(using
                        Granted.SettingsWrite,
                        Writes.Quiet
                    ): Vector[Problems] =
                      val _ = (transactor, creator)
                      Vector.empty
                  val service = maintenance.service(owners, recovery, Some(context.supervisor))
                  Scope.supervised {
                    value(context.supervisor.start())
                    val lease = context.supervisor.lease.getOrElse(fail("no initial lease"))
                    val active = value(context.start(RunJobs.Target("before")))
                    assertEquals(active.row.id, restored.row.id)
                    assert(context.process.began(), "the owned process did not start")
                    val stale = value(context.start(RunJobs.Target("stale")))
                    val report = value(
                      service.restore(
                        archive.file,
                        Maintenance.Force.Confirmed,
                        Duration.ofSeconds(15),
                        Creator.unrecorded
                      )
                    )
                    assertEquals(report.warnings, Vector.empty)
                    assert(context.process.dead())
                    assert(context.replacement.await(Duration.ofSeconds(15)).isDefined)
                    val next = context.supervisor.lease.getOrElse(fail("no lease after restore"))
                    assert(next.owner != lease.owner)
                    assert(next.owner != oldHolder.owner)
                    assert(storage.leases.fenced(lease)(Right(())).isLeft)
                    value(context.supervisor.close())
                    assertEquals(context.calls.get(), Vector(RunJobs.Target("before"), RunJobs.Target("replacement")))
                    assert(storage.runs.found(stale.row.id).isLeft)
                    assertEquals(storage.journal.attempts(restored.row.id), Right(Vector.empty))
                    assertEquals(context.reported.get(), Vector.empty)
                  }
                })
              }
              graph.close()
              Right(())
            })
          }
        }
      }
    }
