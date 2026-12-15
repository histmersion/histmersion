package com.histmersion
package util.database

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.{Problem, Problems}

import com.augustnagro.magnum.{DbTx, Transactor as Magnum}

import java.sql.Connection
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import javax.sql.DataSource

import scala.util.NotGiven
import scala.util.control.{NonFatal, NoStackTrace}

final class PostgresTransactor private[database] (
    pool: DataSource,
    gate: Option[WriteGate],
    observer: Sql.Observer = Sql.Observer.none,
    context: PostgresTransactor.Context = PostgresTransactor.Context(),
    quiet: Option[QuietGate] = None
) extends Transactor,
      SharedTransactor:
  private val reads = Magnum(pool, (connection: Connection) => connection.setReadOnly(true))
  private val writes = Magnum(pool)
  private val current = context.current
  private val snapshots = Magnum(
    pool,
    (connection: Connection) =>
      connection.setReadOnly(true)
      connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ)
  )

  def read[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A =
    if current.isBound then
      val scope = current.get()
      scope.check(pool)
      work(using Connected.Read(scope.connection, observer))
    else fenced(reads.transact(work(using Connected.Read(summon[DbTx], observer))))

  def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    if current.isBound then
      val scope = current.get()
      scope.check(pool)
      if scope.mode == PostgresTransactor.Mode.ReadOnly then
        throw IllegalStateException("a shared read-only transaction cannot be upgraded")
      scope.joined(work(using Connected.Write(scope.connection, observer)))
    else admitted(committed(work))

  def atomically[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    shared(PostgresTransactor.Mode.Write)(work)

  def readOnly[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    shared(PostgresTransactor.Mode.ReadOnly)(work)

  private def admitted[A](work: => Either[Problems, A]): Either[Problems, A] = quiet match
    case Some(guard) => guard(work).flatten
    case None        =>
      gate match
        case Some(writesGate) => writesGate.connected(work).flatten
        case None             => work

  private def shared[A](mode: PostgresTransactor.Mode)(work: => Either[Problems, A]): Either[Problems, A] =
    if current.isBound then
      val scope = current.get()
      scope.check(pool)
      if mode == PostgresTransactor.Mode.Write && scope.mode == PostgresTransactor.Mode.ReadOnly then
        throw IllegalStateException("a shared read-only transaction cannot be upgraded")
      scope.joined(work)
    else
      def opened: Either[Problems, A] =
        try
          val driver = if mode == PostgresTransactor.Mode.ReadOnly then snapshots else writes
          driver.transact {
            val scope = PostgresTransactor.Scope(summon[DbTx], mode, pool)
            scope.owner.lock()
            try
              ScopedValue
                .where(current, scope)
                .call(() =>
                  val answer = scope.joined(work)
                  scope.exception.get().foreach(error => throw error)
                  scope.failure.get() match
                    case Some(problems) => throw PostgresTransactor.RolledBack(problems)
                    case None           => answer
                )
            finally scope.owner.unlock()
          }
        catch case rolledBack: PostgresTransactor.RolledBack => Left(rolledBack.problems)
      admitted(opened)

  def snapshot[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A =
    if current.isBound then
      val scope = current.get()
      scope.check(pool)
      work(using Connected.Read(scope.connection, observer))
    else fenced(snapshots.transact(work(using Connected.Read(summon[DbTx], observer))))

  private def fenced[A](work: => A): A = quiet match
    case Some(guard) => guard(work).fold(problems => throw Problem.Raised(problems), identity)
    case None        =>
      gate match
        case None        => work
        case Some(guard) => guard.connected(work).fold(problems => throw Problem.Raised(problems), identity)

  private def committed[A](work: WriteTx ?=> Either[Problems, A]): Either[Problems, A] =
    try
      writes.transact {
        work(using Connected.Write(summon[DbTx], observer)) match
          case Left(problems) => throw PostgresTransactor.RolledBack(problems)
          case right          => right
      }
    catch case rolledBack: PostgresTransactor.RolledBack => Left(rolledBack.problems)

object PostgresTransactor:
  final class Context:
    private[database] val current = ScopedValue.newInstance[Scope]()

  private[database] enum Mode derives CanEqual:
    case ReadOnly, Write

  final private[database] class Scope(val connection: DbTx, val mode: Mode, pool: DataSource):
    val owner = ReentrantLock()
    val failure = AtomicReference(Option.empty[Problems])
    val exception = AtomicReference(Option.empty[Throwable])

    def check(requested: DataSource): Unit =
      if !owner.isHeldByCurrentThread then
        throw IllegalStateException("a shared transaction belongs to its opening thread")
      if requested ne pool then throw IllegalStateException("a shared transaction belongs to its opening database")

    def joined[A](work: => Either[Problems, A]): Either[Problems, A] =
      try
        val answer = work
        answer.left.foreach(problems =>
          val _ = failure.compareAndSet(None, Some(problems))
        )
        answer
      catch
        case error: InterruptedException =>
          val _ = exception.compareAndSet(None, Some(error))
          throw error
        case NonFatal(error) =>
          val _ = exception.compareAndSet(None, Some(error))
          throw error

  final private class RolledBack(val problems: Problems) extends RuntimeException, NoStackTrace
