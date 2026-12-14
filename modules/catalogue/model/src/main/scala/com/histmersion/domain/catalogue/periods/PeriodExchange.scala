package com.histmersion
package domain.catalogue.periods

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Kind}
import util.identity.Record
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

trait PeriodExchange:
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[StoredPeriod]]

object PeriodExchange:
  trait Repository:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[StoredPeriod]]

  def apply(repository: Repository): PeriodExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends PeriodExchange:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[StoredPeriod]] = repository.records(scope, after, size)

  final class InMemory(state: AtomicReference[PeriodService.State]) extends PeriodExchange:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[StoredPeriod]] =
      val local = state.get().periods.filter(_.dataset == Dataset.Local)
      val missing = local.exists(_.mark.isEmpty)
      if missing then Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Period.entry, Bundle.File.Lines(1))))
      else
        val selected = local
          .flatMap(value => value.mark.map(mark => value -> mark))
          .filter((_, mark) =>
            after.forall(_.precedes(mark.uid)) && Bundle.Time.newer(mark, mark.updated, scope.since).nonEmpty
          )
          .sortWith((a, b) => a._2.uid.precedes(b._2.uid))
          .map(_._1)
        Right(Bundle.PageSize.first(size, selected))
