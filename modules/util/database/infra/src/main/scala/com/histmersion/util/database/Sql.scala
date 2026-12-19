package com.histmersion
package util.database

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.StoredRefusal
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{Query, SqlException, Update}
import io.github.iltotore.iron.constraint.numeric.Positive

import scala.util.Using

object Sql:
  trait Observer:
    def enter(): Unit
    def leave(): Unit

  object Observer:
    def none: Observer = Silent
    private object Silent extends Observer:
      def enter(): Unit = ()
      def leave(): Unit = ()

  extension [A](query: Query[A])
    def rows(using transaction: ReadTx): Either[Problems, Vector[A]] =
      val observer = Connected.observed(transaction)
      observer.enter()
      try stored(query.run()(using Connected.of(transaction)))
      finally observer.leave()

    def streamed[B](fetch: FetchSize)(read: Iterator[A]^ -> B)(using transaction: ReadTx): Either[Problems, B] =
      val observer = Connected.observed(transaction)
      observer.enter()
      try
        stored(
          Using.Manager { resources =>
            read(query.iterator(FetchSize.rows(fetch))(using Connected.of(transaction), resources))
          }.get
        )
      finally observer.leave()

  extension (update: Update)
    def written(using transaction: WriteTx): Int =
      val observer = Connected.observed(transaction)
      observer.enter()
      try update.run()(using Connected.of(transaction))
      finally observer.leave()

  private def stored[A](read: => A): Either[Problems, A] =
    try Right(read)
    catch
      case failure: SqlException =>
        StoredRefusal.within(failure) match
          case Some(refused) if refused.historical =>
            Left(
              NonEmptyVector.one(
                DatabaseProblem.UncorrectedSpan(
                  table = Schema.Table.written(refused.table),
                  column = Schema.Column.written(refused.column)
                )
              )
            )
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
