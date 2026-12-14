package com.histmersion
package domain.library.findings.exchange

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.findings.Finding
import util.data.exchange.Bundle
import util.identity.Record

import java.util.concurrent.atomic.AtomicReference

trait FindingExchange:
  def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[Finding]]

object FindingExchange:
  trait Repository:
    def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Finding]]

  def apply(repository: Repository): FindingExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends FindingExchange:
    def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Finding]] = repository.findings(scope, after, size)

  final class InMemory(state: AtomicReference[LibraryState]) extends FindingExchange:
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
