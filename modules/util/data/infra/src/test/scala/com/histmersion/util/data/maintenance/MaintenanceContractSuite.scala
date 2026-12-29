package com.histmersion
package util.data.maintenance

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.faults.Faults
import util.data.backup.{Backup, BackupService, Restore, StoredArchives, StoredRestore}
import util.database.{Database, DatabaseProblem, DatabaseSettings, Instance, Replacing, Schema, TestDatabase, Writes}
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector
import util.process.{ExitCode, Processes, Run, Tool}
import util.storage.{Content, Files, Location}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.caps.SharedCapability

final class MaintenanceContractSuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres

  private enum Failure derives CanEqual:
    case None, Exit, Thrown, Reconcile

  private trait Fixture extends SharedCapability:
    val schemaVersion: Schema.Version
    val service: MaintenanceService
    val backups: BackupService
    val permit: Permit
    def archive: Backup.File
    val files: Files
    def empty(): Unit
    def occupied(): Unit
    def contents: Vector[String]
    def lossless: Boolean
    def failing(failure: Failure): Unit
    def invalidations: Int

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
  private def creator: Creator = Creator.Unattributed(Creator.Surface.Rest)
  private def table: Schema.Table = Schema.Table("maintenance_contract")
  private def kept: Vector[String] = Vector("!", "é", "𐐀")
  private def file: Backup.File = Backup.File("fixture.dump")
  private def grant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
  private def limits: Run.Limits = Run.Limits(Run.Time(60000L), Run.Output(1048576), Run.Grace(1000L))

  private def injected(source: Restore.Source, failure: AtomicReference[Failure]): Restore.Source = new Restore.Source:
    def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] = source.prepare(file) match
      case Left(problems) => Left(problems)
      case Right(ready)   =>
        Right(new Restore.Prepared:
          def run(): Either[Problems, Backup.Elapsed] = ready.run().flatMap { duration =>
            failure.get() match
              case Failure.Exit   => Left(NonEmptyVector.one(Restore.Refused.ToolFailed(ExitCode(1))))
              case Failure.Thrown => throw IllegalStateException("injected failure after tool completion")
              case Failure.None | Failure.Reconcile => Right(duration)
          })

  private def reconciliation(failure: AtomicReference[Failure]): Vector[Problems] =
    if failure.get() == Failure.Reconcile then Vector(NonEmptyVector.one(Maintenance.Refused.Stopped))
    else Vector.empty

  private def memory(work: Fixture^ -> Unit): Unit =
    val state = AtomicReference(Vector.empty[String])
    val failure = AtomicReference(Failure.None)
    val renewals = AtomicInteger(0)
    val storage = Files.inMemory(Location.Backups)
    assertEquals(storage.write(Backup.File.key(file), Content.utf8("PGDMP memory fixture")), Right(()))
    val restores = new Restore.Source:
      def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] =
        val key = Backup.File.key(file)
        if !storage.plain(key) then Left(NonEmptyVector.one(Backup.Refused.Missing(file)))
        else
          storage.readRange(key, Files.Offset(0L), Files.Count(5L)) match
            case Left(problems)                                         => Left(problems)
            case Right(header) if !header.sameAs(Content.utf8("PGDMP")) =>
              Left(NonEmptyVector.one(Backup.Refused.InvalidArchive(file)))
            case Right(_) =>
              Right(new Restore.Prepared:
                def run(): Either[Problems, Backup.Elapsed] =
                  state.set(kept)
                  Right(Backup.Elapsed(0L)))
    val admission = Permit()
    val site = new Maintenance.Site:
      def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] = injected(restores, failure).prepare(file)
      def guarded(): Either[Problems, Maintenance.Rows] = Right(Maintenance.Rows.counted(state.get()))
      def tables(): Either[Problems, Set[Schema.Table]] = Right(Set(table))
      def vacuum(table: Schema.Table, analyze: Schema.Analyze): Either[Problems, Maintenance.Vacuumed] =
        val _ = analyze
        Right(
          Maintenance.Vacuumed(
            table = table,
            before = Schema.Statistics(Schema.DeadRows(0L), Schema.Bytes(0L)),
            after = Schema.Statistics(Schema.DeadRows(0L), Schema.Bytes(0L)),
            duration = Backup.Elapsed(0L)
          )
        )
      def reindex(slice: Maintenance.Slice, creator: Creator)(using
          Granted.SettingsWrite
      ): Either[Problems, Maintenance.Reindexed] =
        val _ = (slice, creator)
        throw UnsupportedOperationException("the contract does not invoke an owner reindex task")
      def exclusive[A](prepared: Restore.Prepared^, patience: Duration, creator: Creator)(
          body: (Maintenance.Quiet^, Restore.Prepared^) -> Either[Problems, A]
      )(using Granted.SettingsWrite): Either[Problems, A] =
        val _ = (patience, creator)
        val quiet = new Maintenance.Quiet:
          def guarded(): Either[Problems, Maintenance.Rows] = Right(Maintenance.Rows.counted(state.get()))
          def renewed(): Either[Problems, Schema.Version] =
            val _ = renewals.incrementAndGet()
            Right(Schema.Version("116"))
          def reconcile(): Vector[Problems] = reconciliation(failure)
        val ready = new Restore.Prepared:
          def run(): Either[Problems, Backup.Elapsed] =
            Faults.last(prepared.run())(fault => Left(NonEmptyVector.one(fault)))
        body(quiet, ready)
    val dump = new StoredArchives.Dump:
      def write(reservation: Files.Reservation^): Either[Problems, Unit] =
        reservation.write(Content.utf8("PGDMP backup"))
    val archives = StoredArchives(storage, dump, clock, Files.Count(1024L))
    val fixture = new Fixture:
      val schemaVersion: Schema.Version = Schema.Version("116")
      val permit: Permit = admission
      val service: MaintenanceService = MaintenanceService.InMemory(site, permit, Set(table))
      val backups: BackupService = BackupService.InMemory(archives, permit)
      val archive: Backup.File = file
      val files: Files = storage
      def empty(): Unit = state.set(Vector.empty)
      def occupied(): Unit = state.set(Vector("occupied"))
      def contents: Vector[String] = state.get()
      def lossless: Boolean = state.get() == kept
      def failing(next: Failure): Unit = failure.set(next)
      def invalidations: Int = renewals.get()
    work(fixture)

  private def postgres(name: String)(work: Fixture^ -> Unit): Unit =
    TestDatabase.scratchQuery(s"m8_contract_$name") { settings =>
      try postgresOn(settings)(work)
      finally
        Replacing.of(settings).foreach { replacing =>
          TestDatabase.discard(replacing.names.scratch.toString)
          TestDatabase.discard(replacing.names.replaced.toString)
        }
    }

  private def postgresOn(settings: DatabaseSettings)(work: Fixture^ -> Unit): Unit =
    locally {
      TestDatabase.opened(settings, Instance.Holder("m8-maintenance-contract")) { database =>
        val version = database.migrate().fold(problems => fail(problems.toString), identity)
        assert(
          database.transactor
            .write(Right(sql"""CREATE TABLE maintenance_contract (label text PRIMARY KEY);
          INSERT INTO maintenance_contract VALUES ('!'), ('é'), ('𐐀')""".update.written))
            .isRight
        )
        database.queryAccess { access =>
          database
            .holding {
              Files
                .temporary(Location.Backups) {
                  val storage = summon[Files]
                  val before = TestDatabase.contents(settings, Set("log_events", "log_writes", "log_counts"))
                  val processes = Processes.launching(Map(Tool("pg_dump") -> limits, Tool("pg_restore") -> limits))
                  val dump = StoredArchives
                    .postgres(processes, Tool("pg_dump"), settings, Vector.empty)
                    .fold(problems => fail(problems.toString), identity)
                  val archives = StoredArchives(storage, dump, clock, Files.Count(65536L))
                  val createdArchive = archives
                    .create(Backup.Time.now(clock), Backup.Keep(2))
                    .fold(problems => fail(problems.toString), identity)
                  val restores =
                    StoredRestore(
                      storage,
                      processes,
                      Tool("pg_restore"),
                      settings,
                      Restore.Jobs(2),
                      clock,
                      Files.Count(65536L)
                    )
                  val failure = AtomicReference(Failure.None)
                  val invalidated = AtomicInteger(0)
                  val owners = new Maintenance.Owners:
                    def guarded(using ReadTx): Either[Problems, Maintenance.Rows] =
                      sql"SELECT count(*) FROM maintenance_contract"
                        .query[Maintenance.Rows]
                        .rows
                        .map(_.headOption.getOrElse(Maintenance.Rows(0L)))
                    def reindex(slice: Maintenance.Slice, creator: Creator)(using
                        Granted.SettingsWrite
                    ): Either[Problems, Maintenance.Reindexed] =
                      val _ = (slice, creator)
                      throw UnsupportedOperationException("the contract does not invoke an owner reindex task")
                  val recovery = new Maintenance.Recovery:
                    def invalidate()(using quiet: Writes.Quiet): Vector[Problems] =
                      val _ = invalidated.incrementAndGet()
                      Vector.empty
                    def reconcile(transactor: Transactor, creator: Creator)(using
                        granted: Granted.SettingsWrite,
                        quiet: Writes.Quiet
                    ): Vector[Problems] =
                      val _ = creator
                      transactor.write(Right(())).left.toOption.toVector ++ reconciliation(failure)
                  val site =
                    StoredMaintenance(
                      database,
                      access,
                      injected(restores, failure),
                      owners,
                      recovery,
                      Set(table),
                      summon[Database.Held],
                      clock
                    )
                  val admission = Permit()
                  val fixture = new Fixture:
                    val schemaVersion: Schema.Version = version
                    def lossless: Boolean =
                      TestDatabase.contents(settings, Set("log_events", "log_writes", "log_counts")) == before
                    def failing(next: Failure): Unit = failure.set(next)
                    def invalidations: Int = invalidated.get()
                    val permit: Permit = admission
                    val service: MaintenanceService = MaintenanceService(site, permit, Set(table))
                    val backups: BackupService = BackupService(archives, permit)
                    val files: Files = storage
                    val archive: Backup.File = createdArchive.file
                    def empty(): Unit =
                      database.transactor
                        .write(Right(sql"DELETE FROM maintenance_contract".update.written))
                        .fold(problems => fail(problems.toString), _ => ())
                    def occupied(): Unit =
                      empty()
                      database.transactor
                        .write(Right(sql"INSERT INTO maintenance_contract VALUES ('occupied')".update.written))
                        .fold(problems => fail(problems.toString), _ => ())
                    def contents: Vector[String] = database.transactor
                      .read(
                        sql"""SELECT label FROM maintenance_contract ORDER BY label COLLATE "C"""".query[String].rows
                      )
                      .fold(problems => fail(problems.toString), identity)
                  fixture.empty()
                  work(fixture)
                }
                .fold(problems => fail(problems.toString), identity)
            }
            .fold(problems => fail(problems.toString), identity)
        }
      }
    }

  private def within(twin: Twin, name: String)(work: Fixture^ -> Unit): Unit = twin match
    case Twin.Memory   => memory(work)
    case Twin.Postgres => postgres(name)(work)

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: tool and reconciliation failures report the resulting rows and release admission"):
      within(twin, "faults") { fixture =>
        given Granted.SettingsWrite = grant
        Vector(Failure.Exit, Failure.Thrown, Failure.Reconcile).foreach { failure =>
          fixture.empty()
          fixture.failing(failure)
          val result = fixture.service.restore(fixture.archive, Maintenance.Force.Required, Duration.ZERO, creator)
          failure match
            case Failure.Exit =>
              assertEquals(result.left.toOption.map(_.head), Some(Restore.Refused.ToolFailed(ExitCode(1))))
            case Failure.Thrown    => assertEquals(result.left.toOption.map(_.head.outcome), Some(Outcome.Fault))
            case Failure.Reconcile =>
              assertEquals(result.map(_.warnings), Right(Vector(NonEmptyVector.one(Maintenance.Refused.Stopped))))
            case Failure.None => fail("not an injected failure")
          assertEquals(fixture.contents, kept)
          assert(fixture.lossless)
          assertEquals(fixture.permit.active, None)
        }
        fixture.failing(Failure.None)
        assert(fixture.service.restore(fixture.archive, Maintenance.Force.Confirmed, Duration.ZERO, creator).isRight)
        assertEquals(fixture.contents, kept)
        assert(fixture.lossless)
      }

    test(s"${twin.toString}: guarded restore refuses before replacing rows, then restores every guarded row"):
      within(twin, "restore") { fixture =>
        given Granted.SettingsWrite = grant
        given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
        fixture.occupied()
        assertEquals(
          fixture.service
            .restore(fixture.archive, Maintenance.Force.Required, Duration.ZERO, creator)
            .left
            .toOption
            .map(_.head),
          Some(Maintenance.Refused.Guarded(Maintenance.Rows(1L)))
        )
        assertEquals(fixture.contents, Vector("occupied"))
        fixture.empty()
        val restored = fixture.service
          .restore(fixture.archive, Maintenance.Force.Required, Duration.ZERO, creator)
          .fold(problems => fail(problems.toString), identity)
        assertEquals(restored.sourcesBefore, Maintenance.Rows(0L))
        assertEquals(restored.sourcesAfter, Maintenance.Rows(3L))
        assertEquals(restored.schemaVersion, fixture.schemaVersion)
        assertEquals(restored.warnings, Vector.empty)
        assertEquals(fixture.contents, kept)
        assertEquals(fixture.service.status(), None)
        fixture.occupied()
        assert(fixture.service.restore(fixture.archive, Maintenance.Force.Confirmed, Duration.ZERO, creator).isRight)
        assertEquals(fixture.contents, kept)
      }

    test(
      s"${twin.toString}: every restore that replaces rows invalidates the derived figures once; a refused one never"
    ):
      within(twin, "invalidation") { fixture =>
        given Granted.SettingsWrite = grant
        fixture.occupied()
        assert(fixture.service.restore(fixture.archive, Maintenance.Force.Required, Duration.ZERO, creator).isLeft)
        assertEquals(fixture.invalidations, 0)
        fixture.empty()
        assert(fixture.service.restore(fixture.archive, Maintenance.Force.Required, Duration.ZERO, creator).isRight)
        assertEquals(fixture.invalidations, 1)
        assert(fixture.service.restore(fixture.archive, Maintenance.Force.Confirmed, Duration.ZERO, creator).isRight)
        assertEquals(fixture.invalidations, 2)
      }

    test(s"${twin.toString}: backup exclusion lasts through preparation and cancellation releases it"):
      within(twin, "backup") { fixture =>
        given Granted.SettingsWrite = grant
        given Granted.DataBackup = Granted.DataBackup(Principal.Local)
        val backup = fixture.backups
          .prepare(Backup.Time.now(clock), Backup.Keep(2))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(fixture.permit.active, Some(Permit.Operation.Backup))
        assertEquals(
          fixture.service
            .restore(fixture.archive, Maintenance.Force.Confirmed, Duration.ZERO, creator)
            .left
            .toOption
            .map(_.head),
          Some(Permit.Refused.Busy)
        )
        backup.cancel()
        assertEquals(fixture.permit.active, None)
        assert(backup.run().isLeft)
        assert(fixture.service.restore(fixture.archive, Maintenance.Force.Confirmed, Duration.ZERO, creator).isRight)
      }

    test(s"${twin.toString}: vacuum uses registered tables and shares restore admission"):
      within(twin, "vacuum") { fixture =>
        given Granted.SettingsWrite = grant
        val held = fixture.permit.reserve(Permit.Operation.Restore).fold(problems => fail(problems.toString), identity)
        assertEquals(
          fixture.service.vacuum(Vector(table), Schema.Analyze.Refresh, creator).left.toOption.map(_.head),
          Some(Permit.Refused.Busy)
        )
        held.cancel()
        assertEquals(
          fixture.service
            .vacuum(Vector(Schema.Table("foreign")), Schema.Analyze.Refresh, creator)
            .left
            .toOption
            .map(_.head),
          Some(Maintenance.Refused.UnknownTable(Schema.Table("foreign")))
        )
        assertEquals(
          fixture.service.vacuum(Vector(table, table), Schema.Analyze.Refresh, creator).map(_.map(_.table)),
          Right(Vector(table))
        )
      }

    test(s"${twin.toString}: missing and invalid archives leave rows intact and release admission"):
      within(twin, "preflight") { fixture =>
        given Granted.SettingsWrite = grant
        fixture.occupied()
        assertEquals(
          fixture.service
            .restore(Backup.File("absent.dump"), Maintenance.Force.Confirmed, Duration.ZERO, creator)
            .left
            .toOption
            .map(_.head),
          Some(Backup.Refused.Missing(Backup.File("absent.dump")))
        )
        assertEquals(fixture.files.write(Backup.File.key(fixture.archive), Content.utf8("invalid archive")), Right(()))
        assertEquals(
          fixture.service
            .restore(fixture.archive, Maintenance.Force.Confirmed, Duration.ZERO, creator)
            .left
            .toOption
            .map(_.head),
          Some(Backup.Refused.InvalidArchive(fixture.archive))
        )
        assertEquals(fixture.contents, Vector("occupied"))
        assertEquals(fixture.permit.active, None)
      }
  }

  test("Postgres: a restored archive holding spans this version refuses names each column to correct"):
    TestDatabase.scratchQuery("m8_contract_spans") { settings =>
      try
        val _ = TestDatabase.answer(
          settings,
          """CREATE TABLE maintenance_spans (id int PRIMARY KEY, span int8range, kept int8range);
             INSERT INTO maintenance_spans VALUES (1, '[0,5)', '[-30,5)'), (2, '[-14000001,-200)', '[1,2)')"""
        )
        postgresOn(settings) { fixture =>
          given Granted.SettingsWrite = grant
          val restored = fixture.service
            .restore(fixture.archive, Maintenance.Force.Required, Duration.ZERO, creator)
            .fold(problems => fail(problems.toString), identity)
          assertEquals(
            restored.warnings,
            Vector(
              NonEmptyVector.one(
                DatabaseProblem.UncorrectedSpan(
                  table = Schema.Table("maintenance_spans"),
                  column = Schema.Column("span")
                )
              )
            )
          )
          assertEquals(fixture.contents, kept)
        }
      finally
        Replacing.of(settings).foreach { replacing =>
          TestDatabase.discard(replacing.names.scratch.toString)
          TestDatabase.discard(replacing.names.replaced.toString)
        }
    }
