package com.histmersion.util.database

import com.augustnagro.magnum.{Query, SqlException, Update}
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.db.StoredRefusal
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.numeric.Positive
import scala.util.Using

object Sql:
  extension [A](query: Query[A])
    def rows(using transaction: ReadTx): Either[Problems, Vector[A]] =
      stored(query.run()(using Connected.of(transaction)))

    def streamed[B](fetch: FetchSize)(read: Iterator[A]^ -> B)(using transaction: ReadTx): Either[Problems, B] =
      stored(
        Using.Manager { resources =>
          read(query.iterator(FetchSize.rows(fetch))(using Connected.of(transaction), resources))
        }.get
      )

  extension (update: Update)
    def written(using transaction: WriteTx): Int = update.run()(using Connected.of(transaction))

  private def stored[A](read: => A): Either[Problems, A] =
    try Right(read)
    catch
      case failure: SqlException =>
        StoredRefusal.within(failure) match
          case Some(refused) =>
            Left(
              NonEmptyVector.one(
                DatabaseProblem.Unreadable(
                  table = Schema.Table.written(refused.table),
                  column = Schema.Column.written(refused.column)
                )
              )
            )
          case None => throw failure

  type FetchSize = FetchSize.T
  object FetchSize extends Newtype[Int, Positive]:
    private[database] def rows(size: FetchSize): Int = unwrap(size)
