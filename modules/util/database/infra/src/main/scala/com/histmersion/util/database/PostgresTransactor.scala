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
      SharedTransactor,
      Savepoints:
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
    current.bound match
      case Some(scope) =>
        scope.check(pool)
        work(using Connected.Read(scope.connection, observer))
      case None => fenced(reads.transact(work(using Connected.Read(summon[DbTx], observer))))

  def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    current.bound match
      case Some(scope) =>
        scope.check(pool)
        if scope.mode == PostgresTransactor.Mode.ReadOnly then
          throw IllegalStateException("a shared read-only transaction cannot be upgraded")
        scope.joined(work(using Connected.Write(scope.connection, observer)))
      case None => admitted(committed(work))

  def atomically[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    shared(PostgresTransactor.Mode.Write)(work)

  def readOnly[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    shared(PostgresTransactor.Mode.ReadOnly)(work)

  def attempt[A](work: => Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, Either[Problems, A]] =
    current.bound match
      case None         => atomically(attempt(work))
      case Some(parent) =>
        parent.check(pool)
        if parent.mode == PostgresTransactor.Mode.ReadOnly then
          throw IllegalStateException("a shared read-only transaction cannot be upgraded")
        val connection = parent.connection.connection
        val savepoint = connection.setSavepoint()
        val child = PostgresTransactor.Scope(parent.connection, PostgresTransactor.Mode.Write, pool)
        child.owner.lock()
        try
          val result = current.binding(child)(child.joined(work))
          child.exception.get().foreach(error => throw error)
          val answer = child.failure.get().fold(result)(Left(_))
          if answer.isLeft then connection.rollback(savepoint)
          Right(answer)
        catch
          case error: InterruptedException =>
            connection.rollback(savepoint)
            throw error
          case NonFatal(error) =>
            connection.rollback(savepoint)
            throw error
        finally
          child.owner.unlock()
          connection.releaseSavepoint(savepoint)

  private def admitted[A](work: => Either[Problems, A]): Either[Problems, A] = quiet match
    case Some(guard) => guard(work).flatten
    case None        =>
      gate match
        case Some(writesGate) => writesGate.connected(work).flatten
        case None             => work

  private def shared[A](mode: PostgresTransactor.Mode)(work: => Either[Problems, A]): Either[Problems, A] =
    current.bound match
      case Some(scope) =>
        scope.check(pool)
        if mode == PostgresTransactor.Mode.Write && scope.mode == PostgresTransactor.Mode.ReadOnly then
          throw IllegalStateException("a shared read-only transaction cannot be upgraded")
        scope.joined(work)
      case None =>
        def opened: Either[Problems, A] =
          try
            val driver = if mode == PostgresTransactor.Mode.ReadOnly then snapshots else writes
            driver.transact {
              val scope = PostgresTransactor.Scope(summon[DbTx], mode, pool)
              scope.owner.lock()
              try
                current.binding(scope) {
                  val answer = scope.joined(work)
                  scope.exception.get().foreach(error => throw error)
                  scope.failure.get() match
                    case Some(problems) => throw PostgresTransactor.RolledBack(problems)
                    case None           => answer
                }
              finally scope.owner.unlock()
            }
          catch case rolledBack: PostgresTransactor.RolledBack => Left(rolledBack.problems)
        admitted(opened)

  def snapshot[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A =
    current.bound match
      case Some(scope) =>
        scope.check(pool)
        work(using Connected.Read(scope.connection, observer))
      case None => fenced(snapshots.transact(work(using Connected.Read(summon[DbTx], observer))))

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
    private[database] val current = Ambient[Scope]()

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
