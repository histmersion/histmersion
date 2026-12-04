package com.histmersion.util.database

import com.augustnagro.magnum.{Query, Update}
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.numeric.Positive
import scala.util.Using

object Sql:
  extension [A](query: Query[A])
    def rows(using transaction: ReadTx): Vector[A] = query.run()(using Connected.of(transaction))

    def streamed[B](fetch: FetchSize)(read: Iterator[A]^ -> B)(using transaction: ReadTx): B =
      Using.Manager { resources =>
        read(query.iterator(FetchSize.rows(fetch))(using Connected.of(transaction), resources))
      }.get

  extension (update: Update)
    def written(using transaction: WriteTx): Int = update.run()(using Connected.of(transaction))

  type FetchSize = FetchSize.T
  object FetchSize extends Newtype[Int, Positive]:
    private[database] def rows(size: FetchSize): Int = unwrap(size)
