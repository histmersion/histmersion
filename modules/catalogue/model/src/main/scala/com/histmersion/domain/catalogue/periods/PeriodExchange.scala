package com.histmersion
package domain.catalogue.periods

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Kind}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

trait PeriodExchange:
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], HistoricalPeriod.Id]]
  def candidates(using ReadTx): Either[Problems, Vector[StoredPeriod]]
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[StoredPeriod]]

object PeriodExchange:
  trait Repository:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], HistoricalPeriod.Id]]
    def candidates(using ReadTx): Either[Problems, Vector[StoredPeriod]]
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[StoredPeriod]]

  def apply(repository: Repository): PeriodExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends PeriodExchange:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], HistoricalPeriod.Id]] =
      repository.labels(uids)
    def candidates(using ReadTx): Either[Problems, Vector[StoredPeriod]] = repository.candidates
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[StoredPeriod]] = repository.records(scope, after, size)

  final class InMemory(state: SharedState[PeriodService.State]) extends PeriodExchange:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], HistoricalPeriod.Id]] =
      Right(
        state
          .get()
          .periods
          .flatMap(value => value.mark.filter(mark => uids(mark.uid)).map(_.uid -> value.period.id))
          .toMap
      )
    def candidates(using ReadTx): Either[Problems, Vector[StoredPeriod]] = Right(
      state.get().periods.sortBy(value => Bundle.Cursor.lift.carried(value.period.id))(using Bundle.Cursor.codepoint)
    )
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
