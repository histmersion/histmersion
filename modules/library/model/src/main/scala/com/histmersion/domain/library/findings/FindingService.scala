package com.histmersion
package domain.library.findings

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.sources.{Source, SourceService}
import util.database.SharedState
import util.nonempty.NonEmptyVector

trait FindingService:
  def ofSource(citekey: Citekey): Either[Problems, Vector[Finding]]
  def forIds(ids: Vector[Finding.Id]): Either[Problems, Vector[Finding]]

object FindingService:
  def apply(transactor: Transactor, repository: Finding.Repository, sources: SourceService): FindingService =
    Implementation(transactor = transactor, repository = repository, sources = sources)

  private def located(sources: SourceService, citekey: Citekey): Either[Problems, Citekey] =
    sources.current(citekey).flatMap(_.toRight(NonEmptyVector.one(Source.Problem.Missing(citekey))))

  final private class Implementation(transactor: Transactor, repository: Finding.Repository, sources: SourceService)
      extends FindingService:
    def ofSource(citekey: Citekey): Either[Problems, Vector[Finding]] =
      located(sources, citekey).flatMap(current => transactor.read(repository.ofSource(current)))

    def forIds(ids: Vector[Finding.Id]): Either[Problems, Vector[Finding]] =
      if ids.isEmpty then Right(Vector.empty) else transactor.read(repository.forIds(ids.distinct))

  final class InMemory(state: SharedState[LibraryState], sources: SourceService) extends FindingService:
    def ofSource(citekey: Citekey): Either[Problems, Vector[Finding]] =
      located(sources, citekey).map(current =>
        state.get().findings.filter(_.citekey == current).sortWith((left, right) => left.id.precedes(right.id))
      )

    def forIds(ids: Vector[Finding.Id]): Either[Problems, Vector[Finding]] =
      val wanted = ids.toSet
      Right(
        state.get().findings.filter(finding => wanted(finding.id)).sortWith((left, right) => left.id.precedes(right.id))
      )
