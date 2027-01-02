package com.histmersion
package server

import config.settings.Layers
import domain.automation.agents.{Lease, StepTokens}
import domain.automation.models.{
  Admissions,
  Allowance,
  Budgets,
  ModelCooldownService,
  ModelRef,
  PlanPool,
  PlanPoolService,
  PostgresModelCooldownRepository,
  PostgresModelSettingsRepository,
  PostgresPlanPoolRepository,
  PostgresSpendHistory,
  Price,
  ReservingClient,
  Spend,
  Spending,
  Usage
}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.data.backup.Backup
import util.data.maintenance.Maintenance
import util.database.{Database, DatabaseProblem, Instance, TestDatabase, Writes}
import util.http.Http
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Scope}
import util.storage.{Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import java.time.Duration

final class RunRestoreSuite extends FunSuite:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def charged(tokens: Usage.Tokens): Spending.Step =
    val price = value(Price.Spec.prices(Price.Spec("fixture=1000000/0"))).values.head
    val used = Usage(
      input = tokens,
      output = Usage.Tokens.none,
      cacheRead = Usage.Tokens.none,
      cacheWrite = Usage.Tokens.none,
      reasoning = Usage.Tokens.none
    )
    Spending.Step(ModelRef.Wire("local:fixture"), Spend.At.now(LeaseServiceContract.moving), used, price.cost(used))

  private def pricing: Spending =
    val cap = Budgets.Usd.lift.carried(charged(Usage.Tokens(100L)).usd)
    Spending(
      Budgets(
        dailyUsd = cap,
        monthlyUsd = cap,
        Budgets.PerRun(cap, Usage.Tokens(100L)),
        ReservingClient.Weight.lift.carried(Price.Usd.none),
        Usage.Tokens.none
      ),
      Vector.empty,
      Vector.empty,
      value(Price.Spec.prices(Price.Spec("fixture=1000000/0"))),
      PlanPool.Logins.plans
    )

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
            val configured = pricing
            val previous = charged(Usage.Tokens(9L))
            val admissions = Admissions.of(configured.caps, configured.history(Vector(previous)))
            val budget =
              Budgets.Run(Budgets.RunId.lift.carried(StepTokens.run(restored.row.id)), configured.budgets.run)
            admissions.recover(configured.runCaps(budget), value(configured.runHistory(budget.id, Vector(previous))))
            val claim = Admissions.Claim(
              configured.caps.head.key,
              Admissions.Bound.Of(Admissions.Units.usd(charged(Usage.Tokens(1L)).usd))
            )
            val staleReservation = value(admissions.reserve(Vector(claim), Spend.At.now(clock)))
            value(Files.temporary(Location.Backups) {
              val files = summon[Files]
              given Http = TestDataDefaults.offline
              val layers = Layers
                .of(TestDataDefaults.bundled, Layers.UserFile.none, Map.empty)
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
              given Granted.DataBackup = Granted.DataBackup(Principal.Local)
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
                    def invalidate()(using Writes.Quiet): Vector[Problems] =
                      admissions.invalidate()
                      Vector.empty
                    def reconcile(transactor: Transactor, creator: Creator)(using
                        Granted.SettingsWrite,
                        Writes.Quiet
                    ): Vector[Problems] =
                      val _ = creator
                      ModelSpending
                        .restored(admissions, Right(configured), PostgresSpendHistory(), transactor, clock)
                        .left
                        .toOption
                        .toVector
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
                    assertEquals(report.warnings.size, 1, "only the note naming the kept, replaced database")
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
                    assertEquals(admissions.ready, Right(()))
                    assertEquals(
                      admissions.standing(Spend.At.now(clock)).map(_.settled),
                      Vector.fill(2)(Admissions.Units.none)
                    )
                    admissions.recover(
                      configured.runCaps(budget),
                      value(configured.runHistory(budget.id, value(storage.journal.spending(restored.row.id))))
                    )
                    assert(admissions.standing(Spend.At.now(clock)).forall(_.settled == Admissions.Units.none))
                    val fresh = value(admissions.reserve(Vector(claim), Spend.At.now(clock)))
                    assert(fresh.id != staleReservation.id)
                    assertEquals(
                      admissions.settle(staleReservation, Map.empty, Spend.At.now(clock)),
                      Admissions.Settled.Recorded(Admissions.Units.none, Vector.empty)
                    )
                    assert(admissions.standing(Spend.At.now(clock)).exists(_.reserved != Admissions.Units.none))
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

  test("failed spending recovery keeps model admission closed until the database history is read"):
    TestDatabase.scratch("run_spending_recovery") { settings =>
      TestDatabase.opened(settings, Instance.Holder("run-spending-recovery")) { database =>
        val _ = value(database.migrate())
        val configured = pricing
        val clock = LeaseServiceContract.moving
        val admissions = Admissions.of(configured.caps, Vector.empty)
        val refusal = NonEmptyVector.one(Spending.Problem.Unconfigured)
        val history = new Spending.History:
          def since(at: Spend.At)(using ReadTx): Either[Problems, Vector[Spending.Step]] = Left(refusal)
        assertEquals(
          ModelSpending.restored(admissions, Right(configured), history, database.transactor, clock),
          Left(refusal)
        )
        assert(admissions.ready.isLeft)
        assert(admissions.reserve(Vector.empty, Spend.At.now(clock)).isLeft)
        assertEquals(
          ModelSpending.restored(admissions, Left(refusal), PostgresSpendHistory(), database.transactor, clock),
          Left(refusal)
        )
        assert(admissions.ready.isLeft)
        assertEquals(
          ModelSpending.restored(admissions, Right(configured), PostgresSpendHistory(), database.transactor, clock),
          Right(())
        )
        assertEquals(admissions.ready, Right(()))
      }
    }

  test("production spending recovery reads restored settings through the quiet transactor"):
    TestDatabase.scratch("run_spending_quiet") { settings =>
      TestDatabase.opened(settings, Instance.Holder("run-spending-quiet")) { database =>
        given Http = TestDataDefaults.offline
        val clock = LeaseServiceContract.moving
        val layers = value(
          Layers.of(TestDataDefaults.bundled, Layers.UserFile.none, Map.empty).left.map(NonEmptyVector.one)
        )
        val graph = Graph[Layers, Http^{}](layers, clock)
        try
          val spending = ModelSpending(
            value(AgentsComposition.spendingSettings(graph)),
            value(AgentsComposition.modelDefaults(graph)),
            value(AgentsComposition.planSettings(graph)),
            value(AgentsComposition.planProbe(graph)),
            value(AgentsComposition.stepLimits(graph)),
            PostgresModelSettingsRepository(),
            PlanPoolService(database.transactor, PostgresPlanPoolRepository()),
            ModelCooldownService(database.transactor, PostgresModelCooldownRepository()),
            PostgresSpendHistory(),
            database.transactor,
            clock,
            value(RunsComposition.runTokenGrace(graph))
          )
          val admissions = value(spending.admissions)
          val before = value(spending.spending)
          val allowance = value(Allowance.Spec.allowances(Allowance.Spec("local:* = 5 usd/day"))).head
          assertEquals(value(spending.saved.allowanceSet(allowance)), allowance)
          val expected = value(spending.spending)
          assert(expected.caps != before.caps)
          val recovered = database.exclusively(Duration.ofSeconds(15)) {
            val blocked = intercept[Problem.Raised](spending.spending)
            assertEquals(blocked.problems.toVector, Vector(DatabaseProblem.Quiescing))
            spending.restored(admissions, summon[Database.Quiet].transactor)
          }
          assertEquals(recovered, Right(Right(())))
          assertEquals(admissions.ready, Right(()))
          assertEquals(admissions.standing(Spend.At.now(clock)).map(_.cap), expected.caps.sortBy(_.key))
        finally graph.close()
      }
    }
