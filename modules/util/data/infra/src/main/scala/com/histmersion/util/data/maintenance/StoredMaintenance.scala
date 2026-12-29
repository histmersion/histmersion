package com.histmersion
package util.data.maintenance

import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.boundary.faults.Faults
import util.data.backup.{Backup, Restore}
import util.database.{Database, DatabaseProblem, QueryAccess, Schema, SpanCorrection}
import util.nonempty.NonEmptyVector
import util.runtime.Serial

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

final class StoredMaintenance(
    database: Database,
    access: QueryAccess,
    archives: Restore.Source,
    owners: Maintenance.Owners,
    recovery: Maintenance.Recovery,
    registered: Set[Schema.Table],
    held: Database.Held,
    clock: Clock
) extends Maintenance.Site:
  def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] = archives.prepare(file)

  def guarded(): Either[Problems, Maintenance.Rows] = database.transactor.read(owners.guarded)

  def tables(): Either[Problems, Set[Schema.Table]] = database.maintenance.tables(registered)

  def vacuum(table: Schema.Table, analyze: Schema.Analyze): Either[Problems, Maintenance.Vacuumed] =
    val started = clock.instant()
    for
      before <- database.maintenance.state(table, registered)
      _ <- database.maintenance.vacuum(table, registered, analyze)
      after <- database.maintenance.state(table, registered)
    yield Maintenance.Vacuumed(
      table = table,
      before = before,
      after = after,
      duration = Backup.Elapsed.of(Duration.between(started, clock.instant()))
    )

  def reindex(slice: Maintenance.Slice, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Maintenance.Reindexed] =
    owners.reindex(slice, creator)

  def exclusive[A](prepared: Restore.Prepared^, patience: Duration, creator: Creator)(
      work: (Maintenance.Quiet^, Restore.Prepared^) -> Either[Problems, A]
  )(using Granted.SettingsWrite): Either[Problems, A] =
    database
      .exclusively(patience) {
        val quiet = StoredMaintenance.Quiet(database, access, owners, recovery, summon[Database.Quiet], held, creator)
        val attempted = AtomicBoolean(false)
        val ready = new Restore.Prepared:
          def run(): Either[Problems, Backup.Elapsed] =
            restore().map(_.duration)
          override def restore(): Either[Problems, Restore.Completed] =
            attempted.set(true)
            StoredMaintenance.reached(prepared.restore())
        try StoredMaintenance.reached(work(quiet, ready))
        finally
          if attempted.get() then
            val _ = quiet.renewed()
            val _ = quiet.reconcile()
      }
      .flatten

object StoredMaintenance:
  private def reached[A](work: => Either[Problems, A]): Either[Problems, A] =
    try work
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))

  private def notes(work: => Vector[Problems]): Vector[Problems] =
    try work
    catch case Faults.Caught(fault) => Vector(NonEmptyVector.one(fault))

  final private class Quiet(
      database: Database,
      access: QueryAccess,
      owners: Maintenance.Owners,
      recovery: Maintenance.Recovery,
      quiet: Database.Quiet,
      held: Database.Held,
      creator: Creator
  )(using granted: Granted.SettingsWrite)
      extends Maintenance.Quiet:
    private val renewing = Serial()
    private val reconciling = Serial()
    private val schema = AtomicReference(Option.empty[Either[Problems, Schema.Version]])
    private val invalidation: AtomicReference[Vector[Problems]] = AtomicReference(Vector.empty[Problems])
    private val reconciled: AtomicReference[Option[Vector[Problems]]] = AtomicReference(Option.empty[Vector[Problems]])
    private val transactor: Transactor = quiet.transactor

    def guarded(): Either[Problems, Maintenance.Rows] = transactor.read(owners.guarded)

    def renewed(): Either[Problems, Schema.Version] = renewing {
      schema.get() match
        case Some(result) => result
        case None         =>
          val result = reached(database.restored(access)(using quiet, held))
          schema.set(Some(result))
          invalidation.set(notes(recovery.invalidate()(using quiet)))
          result
    }

    def reconcile(): Vector[Problems] = reconciling {
      reconciled.get() match
        case Some(result) => result
        case None         =>
          val result = invalidation.get() ++ notes(recovery.reconcile(transactor, creator)(using granted, quiet)) ++
            notes(uncorrected())
          reconciled.set(Some(result))
          result
    }

    private def uncorrected(): Vector[Problems] =
      transactor.read(SpanCorrection.pending()) match
        case Left(problems) => Vector(problems)
        case Right(found)   =>
          found
            .map(pending => (pending.table, pending.column))
            .distinct
            .map((table, column) => NonEmptyVector.one(DatabaseProblem.UncorrectedSpan(table = table, column = column)))
