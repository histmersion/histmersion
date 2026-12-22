package com.histmersion.domain.research.articles.review

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.research.articles.Slug
import com.histmersion.domain.research.stored.LedgerStored
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresLedgerRepository extends Ledger.Repository:
  def ledgers(slugs: Set[Slug])(using ReadTx): Either[Problems, Map[Slug, Ledger]] =
    val wanted = slugs.toVector
    sql"""SELECT slug, ledger::text FROM review_ledgers WHERE slug = ANY($wanted::text[])
           ORDER BY slug COLLATE "C""""
      .query[(Slug, String)]
      .rows
      .flatMap { found =>
        val read = found.map((slug, document) => slug -> LedgerStored.ledger(document))
        NonEmptyVector.from(read.collect { case (slug, None) => Ledger.Problem.Unreadable(slug) }) match
          case Some(unreadable) => Left(unreadable)
          case None             => Right(read.collect { case (slug, Some(ledger)) => slug -> ledger }.toMap)
      }

  def put(ledger: Ledger, creator: Creator)(using WriteTx): Either[Problems, Unit] =
    val document = LedgerStored.written(ledger)
    val written = StoredCreator.column(creator)
    val _ = sql"""INSERT INTO review_ledgers (slug, ledger, creator, updated_at)
                  VALUES (${ledger.slug}, $document::jsonb, $written, now())
                  ON CONFLICT (slug) DO UPDATE
                    SET ledger = EXCLUDED.ledger, creator = EXCLUDED.creator, updated_at = now()""".update.written
    Right(())
