package com.histmersion
package domain.library.sources

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.media.assets.{Asset, SourceFacts}
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresSourceFacts(repository: Source.Repository) extends SourceFacts:
  def current(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] =
    Citekey.lift
      .parsed(source)
      .left
      .map(_ => NonEmptyVector.one(Asset.Problem.MissingSource(source)))
      .flatMap(key => located(source, key))

  override def admitted(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] =
    Citekey.lift
      .parsed(source)
      .left
      .map(_ => NonEmptyVector.one(Asset.Problem.InvalidSource(source)))
      .flatMap(key => located(source, key))

  private def located(source: Asset.Source, key: Citekey)(using ReadTx): Either[Problems, Asset.Source] =
    for
      alias <- repository.renamed(key)
      found <- repository.find(alias.getOrElse(key))
      stored <- found.toRight(NonEmptyVector.one(Asset.Problem.MissingSource(source)))
    yield Asset.Source.lift.carried(stored.citekey)

  def touch(source: Asset.Source, at: Asset.Time)(using WriteTx): Either[Problems, Unit] =
    val count =
      sql"UPDATE sources SET updated_at = greatest(updated_at + interval '1 microsecond', $at) WHERE citekey = $source".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(Asset.Problem.MissingSource(source)))

  def locked(source: Asset.Source)(using WriteTx): Either[Problems, Asset.Source] =
    sql"""SELECT citekey FROM sources WHERE uid = (
        SELECT uid FROM sources WHERE citekey = coalesce(
          (SELECT citekey FROM source_aliases WHERE alias = $source ORDER BY created_at DESC, citekey COLLATE "C" LIMIT 1), $source)
      ) FOR UPDATE"""
      .query[Asset.Source]
      .rows
      .flatMap(_.headOption.toRight(NonEmptyVector.one(Asset.Problem.MissingSource(source))))
