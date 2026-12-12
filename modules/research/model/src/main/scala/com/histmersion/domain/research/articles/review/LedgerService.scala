package com.histmersion.domain.research.articles.review

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.research.articles.{ResearchState, Slug}
import java.util.concurrent.atomic.AtomicReference

trait LedgerService:
  def ledger(slug: Slug): Either[Problems, Option[Ledger]]
  def ledgers(slugs: Set[Slug]): Either[Problems, Map[Slug, Ledger]]

object LedgerService:
  def apply(transactor: Transactor, repository: Ledger.Repository): LedgerService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Ledger.Repository) extends LedgerService:
    def ledger(slug: Slug): Either[Problems, Option[Ledger]] = ledgers(Set(slug)).map(_.get(slug))

    def ledgers(slugs: Set[Slug]): Either[Problems, Map[Slug, Ledger]] =
      if slugs.isEmpty then Right(Map.empty) else transactor.read(repository.ledgers(slugs))

  final class InMemory(state: AtomicReference[ResearchState]) extends LedgerService:
    def ledger(slug: Slug): Either[Problems, Option[Ledger]] = Right(state.get().ledgers.get(slug))

    def ledgers(slugs: Set[Slug]): Either[Problems, Map[Slug, Ledger]] =
      Right(state.get().ledgers.filter((slug, _) => slugs.contains(slug)))
