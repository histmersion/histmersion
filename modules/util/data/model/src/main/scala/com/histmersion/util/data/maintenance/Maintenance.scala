package com.histmersion
package util.data.maintenance

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.backup.{Backup, Restore}
import util.database.{Schema, Writes}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration
import java.util.Locale

import scala.caps.SharedCapability

object Maintenance:
  enum Force derives CanEqual:
    case Required, Confirmed

  type Rows = Rows.T
  object Rows extends Newtype[Long, Pure]:
    private[maintenance] def empty(rows: Rows): Boolean = unwrap(rows) == 0L
    def counted[A](values: Vector[A]): Rows = carry(values.size.toLong)

  type After = After.T
  object After extends Newtype[String, Pure]:
    def normalized(after: After): Option[After] = Some(unwrap(after).trim).filter(_.nonEmpty).map(carry)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    def bounded[A](limit: Limit, values: Vector[A]): Vector[A] =
      if unwrap(limit) > 0 then values.take(unwrap(limit)) else values

  final case class Slice(after: Option[After], limit: Option[Limit])
  final case class Reindexed(
      sources: Reindexed.Sources,
      chunks: Reindexed.Chunks,
      lastCitekey: Option[After],
      remaining: Reindexed.Sources
  )
  object Reindexed:
    type Sources = Sources.T
    object Sources extends Newtype[Int, Pure]:
      def counted[A](values: Vector[A]): Sources = carry(values.size)
    type Chunks = Chunks.T
    object Chunks extends Newtype[Int, Pure]:
      def counted[A](values: Vector[A]): Chunks = carry(values.size)

  final case class Restored(
      file: Backup.File,
      schemaVersion: Schema.Version,
      sourcesBefore: Rows,
      sourcesAfter: Rows,
      duration: Backup.Elapsed,
      warnings: Vector[Problems]
  )

  final case class Settings(tables: Vector[Schema.Table])

  type Selection = Selection.T
  object Selection extends Newtype[String, Pure]:
    def tables(asked: Vector[Selection], defaults: Vector[Schema.Table]): Vector[Schema.Table] =
      def expanded(values: Vector[Selection]): Vector[String] = values.flatMap(value =>
        unwrap(value).split(",").toVector.map(_.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty)
      )
      val selected = expanded(asked)
      val effective = if selected.nonEmpty then selected else expanded(defaults.map(lift.carried(_)))
      effective.distinct.map(value => Schema.Table.lift.carried(carry(value)))

  final case class Vacuumed(
      table: Schema.Table,
      before: Schema.Statistics,
      after: Schema.Statistics,
      duration: Backup.Elapsed
  )

  object Vacuum:
    trait Progress extends SharedCapability:
      def completed(table: Vacuumed): Either[Problems, Unit]

    object Progress:
      def silent: Progress = new Progress:
        def completed(table: Vacuumed): Either[Problems, Unit] =
          val _ = table
          Right(())

    trait Prepared extends SharedCapability:
      def run(progress: Progress): Either[Problems, Vector[Vacuumed]]
      def run(): Either[Problems, Vector[Vacuumed]] = run(Progress.silent)
      def cancel(): Unit

  trait Quiet extends SharedCapability:
    def guarded(): Either[Problems, Rows]
    def renewed(): Either[Problems, Schema.Version]
    def reconcile(): Vector[Problems]

  trait Recovery extends SharedCapability:
    def invalidate()(using quiet: Writes.Quiet): Vector[Problems]
    def reconcile(transactor: Transactor, creator: Creator)(using
        granted: Granted.SettingsWrite,
        quiet: Writes.Quiet
    ): Vector[Problems]

  trait Owners extends SharedCapability:
    def guarded(using ReadTx): Either[Problems, Rows]
    def reindex(slice: Slice, creator: Creator)(using Granted.SettingsWrite): Either[Problems, Reindexed]

  trait Site extends SharedCapability:
    def prepare(file: Backup.File): Either[Problems, Restore.Prepared^]
    def guarded(): Either[Problems, Rows]
    def exclusive[A](prepared: Restore.Prepared^, patience: Duration, creator: Creator)(
        work: (Quiet^, Restore.Prepared^) -> Either[Problems, A]
    )(using Granted.SettingsWrite): Either[Problems, A]
    def tables(): Either[Problems, Set[Schema.Table]]
    def vacuum(table: Schema.Table, analyze: Schema.Analyze): Either[Problems, Vacuumed]
    def reindex(slice: Slice, creator: Creator)(using Granted.SettingsWrite): Either[Problems, Reindexed]

  enum Refused extends Problem derives CanEqual:
    case Guarded(rows: Rows)
    case UnknownTable(table: Schema.Table)
    case ReindexUnavailable
    case EmptyTables, Stopped
    def outcome: Outcome = this match
      case Guarded(_)         => Outcome.Conflict
      case UnknownTable(_)    => Outcome.Usage
      case ReindexUnavailable => Outcome.Unavailable
      case EmptyTables        => Outcome.Usage
      case Stopped            => Outcome.Unavailable
