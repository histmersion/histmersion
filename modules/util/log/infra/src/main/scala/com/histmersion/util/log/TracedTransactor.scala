package com.histmersion
package util.log

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

import scala.util.NotGiven

final class TracedTransactor(underlying: Transactor, tracing: Tracing) extends Transactor:
  def read[A](work: ReadTx ?=> A)(using NotGiven[ReadTx]): A = underlying.read(work)

  def write[A](work: WriteTx ?=> Either[Problems, A])(using NotGiven[ReadTx]): Either[Problems, A] =
    tracing.span match
      case None       => underlying.write(work)
      case Some(span) =>
        underlying.write(TracedTransactor.told(span.trace) match
          case Left(problems) => Left(problems)
          case Right(())      => work)

object TracedTransactor:
  def told(trace: Trace)(using WriteTx): Either[Problems, Unit] =
    sql"SELECT set_config('histmersion.trace', ${trace.id}::text, true)".query[String].rows match
      case Left(problems) => Left(problems)
      case Right(_)       =>
        trace.label match
          case None        => Right(())
          case Some(label) =>
            sql"SELECT set_config('histmersion.trace_label', $label, true)".query[String].rows match
              case Left(problems) => Left(problems)
              case Right(_)       => Right(())
