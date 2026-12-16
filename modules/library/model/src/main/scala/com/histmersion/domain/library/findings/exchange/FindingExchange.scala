package com.histmersion
package domain.library.findings.exchange

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.findings.Finding
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.Record

trait FindingExchange:
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Finding.Id]]
  def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[Finding]]

object FindingExchange:
  trait Repository:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Finding.Id]]
    def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Finding]]

  def apply(repository: Repository): FindingExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends FindingExchange:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Finding.Id]] =
      repository.labels(uids)
    def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Finding]] = repository.findings(scope, after, size)

  final class InMemory(state: SharedState[LibraryState]) extends FindingExchange:
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Finding.Id]] =
      Right(state.get().findings.filter(value => uids(value.uid)).map(value => value.uid -> value.id).toMap)
    def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Finding]] = Right(
      Bundle.PageSize.first(
        size,
        state
          .get()
          .findings
          .filter(finding =>
            after.forall(_.precedes(finding.uid)) &&
              Bundle.Time.newer(finding, Bundle.Time.lift.carried(finding.updated), scope.since).nonEmpty
          )
          .sortWith((left, right) => left.uid.precedes(right.uid))
      )
    )
