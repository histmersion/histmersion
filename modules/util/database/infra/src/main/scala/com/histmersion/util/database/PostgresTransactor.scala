package com.histmersion
package util.database

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems

import com.augustnagro.magnum.{DbTx, Transactor as Magnum}

import java.sql.Connection
import javax.sql.DataSource

import scala.util.NotGiven
import scala.util.control.NoStackTrace

final class PostgresTransactor private[database] (
    pool: DataSource,
    gate: Option[WriteGate],
    observer: Sql.Observer = Sql.Observer.none
) extends Transactor:
  private val reads = Magnum(pool, (connection: Connection) => connection.setReadOnly(true))
  private val writes = Magnum(pool)

  def read[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A =
    reads.transact(work(using Connected.Read(summon[DbTx], observer)))

  def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    gate match
      case Some(writesGate) => writesGate.admit(committed(work)).flatten
      case None             => committed(work)

  private def committed[A](work: WriteTx ?=> Either[Problems, A]): Either[Problems, A] =
    try
      writes.transact {
        work(using Connected.Write(summon[DbTx], observer)) match
          case Left(problems) => throw PostgresTransactor.RolledBack(problems)
          case right          => right
      }
    catch case rolledBack: PostgresTransactor.RolledBack => Left(rolledBack.problems)

object PostgresTransactor:
  final private class RolledBack(val problems: Problems) extends RuntimeException, NoStackTrace
