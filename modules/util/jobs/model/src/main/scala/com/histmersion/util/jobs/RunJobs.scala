package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater

import java.time.{Clock, Duration, Instant}
import java.time.temporal.ChronoUnit
import java.util.Locale

trait RunJobs:
  def insert(row: RunJobs.Row)(using Creator): Either[Problems, RunJobs.Row]
  def found(id: Id[RunJobs.Row]): Either[Problems, RunJobs.Row]
  def locked(id: Id[RunJobs.Row])(using Creator): Either[Problems, RunJobs.Row]
  def listed: Either[Problems, Vector[RunJobs.Row]]
  def recent(statuses: Set[RunJobs.Status], since: RunJobs.Stamp): Either[Problems, Vector[RunJobs.Row]]
  def latest(
      pipeline: RunJobs.Pipeline,
      target: RunJobs.Target,
      excluded: Set[RunJobs.Status],
      dry: RunJobs.Dry
  ): Either[Problems, Option[RunJobs.Row]]
  def matching(
      status: RunJobs.Status,
      limit: RunJobs.Limit,
      pipelines: Option[Set[RunJobs.Pipeline]] = None
  ): Either[Problems, Vector[RunJobs.Row]]
  def due(asked: RunJobs.Due): Either[Problems, RunJobs.Found]
  def every(status: RunJobs.Status): Either[Problems, RunJobs.Found]
  def counted(statuses: Set[RunJobs.Status]): Either[Problems, Map[RunJobs.Status, RunJobs.Count]]
  def transition(row: RunJobs.Row, expected: RunJobs.Status)(using Creator): Either[Problems, RunJobs.Row]

object RunJobs:
  final case class Due(waiting: Status, paused: Status, at: Stamp, pipelines: Set[Pipeline]) derives CanEqual:
    private[jobs] def admits(row: Row): Boolean =
      pipelines.contains(row.pipeline) &&
        (row.status == waiting || row.status == paused && row.observed.resumeAt.exists(Ordering[Stamp].lteq(_, at)))

  final case class Found(rows: Vector[Row], unreadable: Vector[Problems]) derives CanEqual

  object Found:
    def of(rows: Vector[Row]): Found = Found(rows, Vector.empty)

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    def none: Count = Count(0L)
    private[jobs] def of(count: Int): Count = carry(count.toLong)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Greater[0]]:
    def one: Limit = Limit(1)
    private[jobs] def applied[A](limit: Limit, rows: Vector[A]): Vector[A] = rows.take(unwrap(limit))

  final case class Row(
      id: Id[Row],
      status: Status,
      pipeline: Pipeline,
      target: Target,
      params: Document,
      dry: Dry,
      creator: Creator,
      created: Stamp,
      updated: Stamp,
      starter: Option[Principal] = None,
      specification: Specification = Specification.empty,
      observed: Observed = Observed.empty
  ) derives CanEqual

  final case class Specification(
      version: Option[Version],
      targetKind: Option[TargetKind],
      citekey: Option[Citekey],
      model: Option[Model],
      budgetUsd: Option[BudgetUsd],
      budgetTokens: Option[BudgetTokens],
      acquireItem: Option[AcquireItem],
      goal: Option[Goal],
      parent: Option[Id[Row]],
      origin: Option[Origin],
      manager: Option[Manager],
      managerItem: Option[ManagerItem]
  ) derives CanEqual

  object Specification:
    def empty: Specification = Specification(None, None, None, None, None, None, None, None, None, None, None, None)

  final case class Observed(
      progress: Option[Progress],
      error: Option[Entries],
      warnings: Vector[Warning],
      result: Option[Document],
      resumeAt: Option[Stamp],
      heartbeat: Option[Stamp],
      continuation: Option[Continuation] = None
  ) derives CanEqual

  object Observed:
    def empty: Observed =
      Observed(progress = None, error = None, Vector.empty, result = None, resumeAt = None, heartbeat = None)

  final case class Continuation(
      seq: Continuation.Seq,
      name: Continuation.Name,
      output: Document,
      writes: Vector[Document],
      offset: Continuation.Offset = Continuation.Offset.start
  ) derives CanEqual

  object Continuation:
    type Seq = Seq.T
    object Seq extends Newtype[Int, Pure]
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Offset = Offset.T
    object Offset extends Newtype[Int, Greater[-1]]:
      def start: Offset = Offset(0)
      def next(offset: Offset): Option[Offset] =
        if unwrap(offset) == Int.MaxValue then None else refine(unwrap(offset) + 1).toOption
      def remaining[A](offset: Offset, values: Vector[A]): Option[Vector[A]] =
        Option.when(unwrap(offset) <= values.size)(values.drop(unwrap(offset)))

  type Version = Version.T
  object Version extends Newtype[Int, Pure]

  type TargetKind = TargetKind.T
  object TargetKind extends Newtype[String, Pure]

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type Model = Model.T
  object Model extends Newtype[String, Pure]

  type BudgetUsd = BudgetUsd.T
  object BudgetUsd extends Newtype[BigDecimal, Pure]

  type BudgetTokens = BudgetTokens.T
  object BudgetTokens extends Newtype[Long, Pure]

  type AcquireItem = AcquireItem.T
  object AcquireItem extends Newtype[Int, Pure]

  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]

  type Origin = Origin.T
  object Origin extends Newtype[String, Pure]:
    enum Mode derives CanEqual:
      case Automatic, Manual, Unknown
    def mode(origin: Option[Origin]): Mode = origin.map(value => unwrap(value).trim.toLowerCase(Locale.ROOT)) match
      case Some("person")                                   => Mode.Manual
      case Some("scheduler" | "run" | "ingest" | "manager") => Mode.Automatic
      case Some(_) | None                                   => Mode.Unknown

  type Manager = Manager.T
  object Manager extends Newtype[String, Pure]

  type ManagerItem = ManagerItem.T
  object ManagerItem extends Newtype[Long, Pure]

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]

  type Entries = Entries.T
  object Entries extends Newtype[String, Pure]:
    private[jobs] def text(entries: Entries): String = unwrap(entries)
    private[jobs] def of(document: String): Entries = carry(document)

  type Warning = Warning.T
  object Warning extends Newtype[String, Pure]:
    def matching(warnings: Vector[Warning], prefix: Warning): Vector[Warning] =
      warnings.filter(warning => unwrap(warning).startsWith(unwrap(prefix)))

  type Status = Status.T
  object Status extends Newtype[String, Pure]

  type Pipeline = Pipeline.T
  object Pipeline extends Newtype[String, Pure]

  type Target = Target.T
  object Target extends Newtype[String, Pure]

  type Document = Document.T
  object Document extends Newtype[String, Pure]

  type Stamp = Stamp.T
  object Stamp extends Newtype[Instant, Pure]:
    def now(clock: Clock): Stamp = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
    def dayStart(clock: Clock): Stamp = carry(clock.instant().truncatedTo(ChronoUnit.DAYS))
    def after(stamp: Stamp, period: Duration): Stamp = carry(unwrap(stamp).plus(period))
    def elapsed(since: Stamp, now: Stamp): Duration = Duration.between(unwrap(since), unwrap(now))
    given Ordering[Stamp] = Ordering.by(unwrap)

  enum Dry derives CanEqual:
    case Yes, No

  enum Refused extends Problem derives CanEqual:
    case Missing(id: Id[Row])
    case Concurrent(id: Id[Row])
    case Unreadable(id: Id[Row])
    def outcome: Outcome = this match
      case Missing(_)    => Outcome.NotFound
      case Concurrent(_) => Outcome.Conflict
      case Unreadable(_) => Outcome.Fault

  trait Repository:
    def insert(row: Row)(using WriteTx): Either[Problems, Row]
    def found(id: Id[Row])(using ReadTx): Either[Problems, Option[Row]]
    def locked(id: Id[Row])(using WriteTx): Either[Problems, Option[Row]]
    def listed(using ReadTx): Either[Problems, Vector[Row]]
    def recent(statuses: Set[Status], since: Stamp)(using ReadTx): Either[Problems, Vector[Row]]
    def latest(pipeline: Pipeline, target: Target, excluded: Set[Status], dry: Dry)(using
        ReadTx
    ): Either[Problems, Option[Row]]
    def matching(status: Status, limit: Limit, pipelines: Option[Set[Pipeline]])(using
        ReadTx
    ): Either[Problems, Vector[Row]]
    def due(asked: Due)(using ReadTx): Either[Problems, Found]
    def every(status: Status)(using ReadTx): Either[Problems, Found]
    def counted(statuses: Set[Status])(using ReadTx): Either[Problems, Map[Status, Count]]
    def transition(row: Row, expected: Status)(using WriteTx): Either[Problems, Row]

  def apply(transactor: Transactor, repository: Repository): RunJobs = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends RunJobs:
    def insert(row: Row)(using Creator): Either[Problems, Row] = transactor.write(repository.insert(row))
    def found(id: Id[Row]): Either[Problems, Row] =
      transactor.read(repository.found(id)).flatMap(_.toRight(NonEmptyVector.one(Refused.Missing(id))))
    def listed: Either[Problems, Vector[Row]] = transactor.read(repository.listed)
    def recent(statuses: Set[Status], since: Stamp): Either[Problems, Vector[Row]] =
      transactor.read(repository.recent(statuses, since))
    def latest(pipeline: Pipeline, target: Target, excluded: Set[Status], dry: Dry): Either[Problems, Option[Row]] =
      transactor.read(repository.latest(pipeline, target, excluded, dry))
    def matching(status: Status, limit: Limit, pipelines: Option[Set[Pipeline]]): Either[Problems, Vector[Row]] =
      transactor.read(repository.matching(status, limit, pipelines))
    def due(asked: Due): Either[Problems, Found] = transactor.read(repository.due(asked))
    def every(status: Status): Either[Problems, Found] = transactor.read(repository.every(status))
    def counted(statuses: Set[Status]): Either[Problems, Map[Status, Count]] =
      transactor.read(repository.counted(statuses))
    def locked(id: Id[Row])(using Creator): Either[Problems, Row] =
      transactor.write(repository.locked(id)).flatMap(_.toRight(NonEmptyVector.one(Refused.Missing(id))))
    def transition(row: Row, expected: Status)(using Creator): Either[Problems, Row] =
      transactor.write(repository.transition(row, expected))

  def ordered(rows: Vector[Row]): Vector[Row] = rows.sortWith(newer)

  private[jobs] def isRecent(row: Row, statuses: Set[Status], since: Stamp): Boolean =
    statuses.contains(row.status) || Ordering[Stamp].gteq(row.created, since)

  private def newer(left: Row, right: Row): Boolean =
    val time = Ordering[Stamp].compare(left.created, right.created)
    if time == 0 then right.id.precedes(left.id) else time > 0

  final class InMemory(state: SharedState[Map[Id[Row], Row]]) extends RunJobs:
    def locked(id: Id[Row])(using Creator): Either[Problems, Row] = state.atomically(found(id))
    def insert(row: Row)(using Creator): Either[Problems, Row] = state.atomically {
      if state.get().contains(row.id) then Left(NonEmptyVector.one(Refused.Concurrent(row.id)))
      else
        val _ = state.updateAndGet(_.updated(row.id, row))
        Right(row)
    }
    def found(id: Id[Row]): Either[Problems, Row] =
      state.get().get(id).toRight(NonEmptyVector.one(Refused.Missing(id)))
    def listed: Either[Problems, Vector[Row]] = Right(ordered(state.get().values.toVector))
    def recent(statuses: Set[Status], since: Stamp): Either[Problems, Vector[Row]] =
      Right(ordered(state.get().values.toVector.filter(row => isRecent(row, statuses, since))))
    def latest(pipeline: Pipeline, target: Target, excluded: Set[Status], dry: Dry): Either[Problems, Option[Row]] =
      Right(
        state
          .get()
          .valuesIterator
          .filter(row =>
            row.pipeline == pipeline && row.target == target && row.dry == dry && !excluded.contains(row.status)
          )
          .foldLeft(Option.empty[Row]) { (best, row) =>
            best match
              case Some(kept) if !newer(left = row, right = kept) => best
              case Some(_) | None                                 => Some(row)
          }
      )
    def matching(status: Status, limit: Limit, pipelines: Option[Set[Pipeline]]): Either[Problems, Vector[Row]] =
      val rows = state
        .get()
        .valuesIterator
        .filter(row => row.status == status && pipelines.forall(_.contains(row.pipeline)))
        .toVector
      Right(Limit.applied(limit, ordered(rows).reverse))
    def due(asked: Due): Either[Problems, Found] =
      Right(Found.of(ordered(state.get().valuesIterator.filter(asked.admits).toVector).reverse))
    def every(status: Status): Either[Problems, Found] =
      Right(Found.of(ordered(state.get().valuesIterator.filter(_.status == status).toVector).reverse))
    def counted(statuses: Set[Status]): Either[Problems, Map[Status, Count]] =
      val rows = state.get().values.toVector
      Right(
        statuses.toVector.flatMap { status =>
          val found = rows.count(_.status == status)
          Option.when(found > 0)(status -> Count.of(found))
        }.toMap
      )
    def transition(row: Row, expected: Status)(using Creator): Either[Problems, Row] = state.atomically {
      state.get().get(row.id) match
        case None                                        => Left(NonEmptyVector.one(Refused.Missing(row.id)))
        case Some(current) if current.status != expected => Left(NonEmptyVector.one(Refused.Concurrent(row.id)))
        case Some(current)                               =>
          val kept = current
            .modify(_.status)
            .setTo(row.status)
            .modify(_.updated)
            .setTo(row.updated)
            .modify(_.starter)
            .setTo(row.starter)
            .modify(_.specification)
            .setTo(row.specification)
            .modify(_.observed)
            .setTo(row.observed)
          val _ = state.updateAndGet(_.updated(row.id, kept))
          Right(kept)
    }
