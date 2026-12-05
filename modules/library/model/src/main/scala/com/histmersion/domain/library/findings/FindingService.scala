package com.histmersion.domain.library.findings

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.sources.{Source, SourceService}
import com.histmersion.util.nonempty.NonEmptyVector
import java.util.concurrent.atomic.AtomicReference

trait FindingService:
  def ofSource(citekey: Citekey): Either[Problems, Vector[Finding]]

object FindingService:
  def apply(transactor: Transactor, repository: Finding.Repository, sources: SourceService): FindingService =
    Implementation(transactor = transactor, repository = repository, sources = sources)

  private def located(sources: SourceService, citekey: Citekey): Either[Problems, Citekey] =
    sources.current(citekey).flatMap(_.toRight(NonEmptyVector.one(Source.Problem.Missing(citekey))))

  final private class Implementation(transactor: Transactor, repository: Finding.Repository, sources: SourceService)
      extends FindingService:
    def ofSource(citekey: Citekey): Either[Problems, Vector[Finding]] =
      located(sources, citekey).flatMap(current => transactor.read(repository.ofSource(current)))

  final class InMemory(state: AtomicReference[LibraryState], sources: SourceService) extends FindingService:
    def ofSource(citekey: Citekey): Either[Problems, Vector[Finding]] =
      located(sources, citekey).map(current => state.get().findings.filter(_.citekey == current).sortBy(_.id))
