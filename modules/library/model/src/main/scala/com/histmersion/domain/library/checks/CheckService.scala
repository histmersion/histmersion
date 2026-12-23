package com.histmersion
package domain.library.checks

import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.citations.Edge
import domain.library.formatting.Format
import domain.library.sources.{Body, SourceService}
import util.database.SharedState

trait CheckService:
  def report(rules: Vector[Check.Rule]): Either[Problems, Vector[Check]]
  def resolve(using Granted.LibraryRepair): Either[Problems, Edge.Count]
  def reindex(using Granted.LibraryRepair): Either[Problems, Check.Reindexed]
  def fix(using Granted.LibraryRepair): Either[Problems, Check.Fixed] =
    for
      resolved <- resolve
      reindexed <- reindex
    yield Check.Fixed(resolved = resolved, reindexed = reindexed)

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

  private def reindexed(site: Site, shelf: Either[Problems, Shelf])(using
      Granted.LibraryRepair
  ): Either[Problems, Check.Reindexed] =
    shelf.map(_.unindexed).map { stale =>
      val batch = Shelf.budgeted(stale, site.budget)
      val written = batch.flatMap(scanned => site.sources.reindexed(scanned.citekey).toOption)
      Check.Reindexed(
        sources = Check.Count.of(written.size),
        chunks = Check.Count.of(written.map(_.chunks.size).sum),
        remaining = Check.Count.of(stale.size - batch.size)
      )
    }

  final private class Implementation(transactor: Transactor, repository: Check.Repository, site: Site)
      extends CheckService:
    def report(rules: Vector[Check.Rule]): Either[Problems, Vector[Check]] =
      transactor.read(repository.shelf).map(shelf => reported(shelf, rules, site))

    def resolve(using Granted.LibraryRepair): Either[Problems, Edge.Count] = site.sources.resolve(Check.fixer)

    def reindex(using Granted.LibraryRepair): Either[Problems, Check.Reindexed] =
      reindexed(site, transactor.read(repository.shelf))

  final class InMemory(state: SharedState[LibraryState], site: Site) extends CheckService:
    def report(rules: Vector[Check.Rule]): Either[Problems, Vector[Check]] =
      Right(reported(shelved(state.get()), rules, site))

    def resolve(using Granted.LibraryRepair): Either[Problems, Edge.Count] = site.sources.resolve(Check.fixer)

    def reindex(using Granted.LibraryRepair): Either[Problems, Check.Reindexed] =
      reindexed(site, Right(shelved(state.get())))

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
