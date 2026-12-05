package com.histmersion.domain.library.checks

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.formatting.Format
import com.histmersion.domain.library.sources.{Body, SourceService}
import java.util.concurrent.atomic.AtomicReference

trait CheckService:
  def report(rules: Vector[Check.Rule]): Either[Problems, Vector[Check]]
  def fix(using Granted.LibraryWrite): Either[Problems, Check.Fixed]

object CheckService:
  final case class Site(
      sources: SourceService,
      suggestions: Check.Suggestions,
      budget: Check.Budget,
      parser: Format.Parser
  )

  def apply(transactor: Transactor, repository: Check.Repository, site: Site): CheckService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def reported(shelf: Shelf, rules: Vector[Check.Rule], site: Site): Vector[Check] =
    rules.map(rule => Check(rule, shelf.found(rule, site.suggestions, site.parser)))

  private def fixed(site: Site, shelf: () => Either[Problems, Shelf])(using
      Granted.LibraryWrite
  ): Either[Problems, Check.Fixed] =
    for
      resolved <- site.sources.resolve(Check.fixer)
      stale <- shelf().map(_.unindexed)
    yield
      val batch = Shelf.budgeted(stale, site.budget)
      val written = batch.flatMap(scanned => site.sources.reindexed(scanned.citekey).toOption)
      Check.Fixed(
        resolved = resolved,
        reindexed = Check.Reindexed(
          sources = Check.Count.of(written.size),
          chunks = Check.Count.of(written.map(_.chunks.size).sum),
          remaining = Check.Count.of(stale.size - batch.size)
        )
      )

  final private class Implementation(transactor: Transactor, repository: Check.Repository, site: Site)
      extends CheckService:
    def report(rules: Vector[Check.Rule]): Either[Problems, Vector[Check]] =
      transactor.read(repository.shelf).map(shelf => reported(shelf, rules, site))

    def fix(using Granted.LibraryWrite): Either[Problems, Check.Fixed] =
      fixed(site, () => transactor.read(repository.shelf))

  final class InMemory(state: AtomicReference[LibraryState], site: Site) extends CheckService:
    def report(rules: Vector[Check.Rule]): Either[Problems, Vector[Check]] =
      Right(reported(shelved(state.get()), rules, site))

    def fix(using Granted.LibraryWrite): Either[Problems, Check.Fixed] =
      fixed(site, () => Right(shelved(state.get())))

  private def shelved(library: LibraryState): Shelf =
    Shelf(
      sources = library.sources.values.toVector,
      findings = library.findings,
      edges = library.edges,
      parked = library.unresolved,
      scans = library.scans.toVector.map((citekey, scan) =>
        Check.Scanned.of(citekey, scan, library.bodies.getOrElse(citekey, Body.empty))
      )
    )
