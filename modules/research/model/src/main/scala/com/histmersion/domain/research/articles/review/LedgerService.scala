package com.histmersion
package domain.research.articles.review

import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.research.articles.{ResearchState, Slug}
import util.database.SharedState

import hearth.kindlings.optics.syntax.*

trait LedgerService:
  def ledger(slug: Slug): Either[Problems, Option[Ledger]]
  def ledgers(slugs: Set[Slug]): Either[Problems, Map[Slug, Ledger]]
  def settled(slugs: Set[Slug]): Either[Problems, Set[Slug]]
  def put(ledger: Ledger, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Ledger]

object LedgerService:
  def apply(transactor: Transactor, repository: Ledger.Repository): LedgerService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Ledger.Repository) extends LedgerService:
    def ledger(slug: Slug): Either[Problems, Option[Ledger]] = ledgers(Set(slug)).map(_.get(slug))

    def ledgers(slugs: Set[Slug]): Either[Problems, Map[Slug, Ledger]] =
      if slugs.isEmpty then Right(Map.empty) else transactor.read(repository.ledgers(slugs))

    def settled(slugs: Set[Slug]): Either[Problems, Set[Slug]] =
      if slugs.isEmpty then Right(Set.empty) else transactor.read(repository.settled(slugs))

    def put(ledger: Ledger, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Ledger] =
      transactor.write(repository.put(ledger, creator)).map(_ => ledger)

  final class InMemory(state: SharedState[ResearchState]) extends LedgerService:
    def ledger(slug: Slug): Either[Problems, Option[Ledger]] =
      Right(state.get().ledgers.get(slug))

    def ledgers(slugs: Set[Slug]): Either[Problems, Map[Slug, Ledger]] =
      Right(state.get().ledgers.filter((slug, _) => slugs.contains(slug)))

    def settled(slugs: Set[Slug]): Either[Problems, Set[Slug]] =
      ledgers(slugs).map(_.collect { case (slug, ledger) if ledger.openMajors.isEmpty => slug }.toSet)

    def put(ledger: Ledger, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Ledger] =
      val _ = state.updateAndGet(_.modify(_.ledgers).using(_.updated(ledger.slug, ledger)))
      Right(ledger)
