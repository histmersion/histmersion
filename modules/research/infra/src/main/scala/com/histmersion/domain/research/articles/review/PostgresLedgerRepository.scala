package com.histmersion
package domain.research.articles.review

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.research.articles.Slug
import domain.research.stored.LedgerStored
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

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

  def settled(slugs: Set[Slug])(using ReadTx): Either[Problems, Set[Slug]] =
    val wanted = slugs.toVector
    sql"""SELECT slug FROM review_ledgers WHERE slug = ANY($wanted::text[]) AND open_majors = 0
           ORDER BY slug COLLATE "C""""
      .query[Slug]
      .rows
      .map(_.toSet)

  def put(ledger: Ledger, creator: Creator)(using WriteTx): Either[Problems, Unit] =
    val document = LedgerStored.written(ledger)
    val written = StoredCreator.column(creator)
    val _ = sql"""INSERT INTO review_ledgers (slug, ledger, creator, updated_at)
                  VALUES (${ledger.slug}, $document::jsonb, $written, now())
                  ON CONFLICT (slug) DO UPDATE
                    SET ledger = EXCLUDED.ledger, creator = EXCLUDED.creator, updated_at = now()""".update.written
    Right(())
