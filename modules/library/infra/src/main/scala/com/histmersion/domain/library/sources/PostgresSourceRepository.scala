package com.histmersion.domain.library.sources

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.rows

final class PostgresSourceRepository extends Source.Repository:
  def find(citekey: Citekey)(using ReadTx): Either[Problems, Option[Source]] =
    sql"${SourceRow.selected} WHERE citekey = $citekey"
      .query[SourceRow]
      .rows
      .flatMap(found => SourceRow.decoded(found.map(_.source)))
      .map(_.headOption)

  def body(citekey: Citekey)(using ReadTx): Either[Problems, Body] =
    sql"SELECT ord, heading, body FROM source_chunks WHERE citekey = $citekey ORDER BY ord"
      .query[(Body.Chunk.Ord, Option[Body.Heading], Body.Text)]
      .rows
      .flatMap { chunks =>
        if chunks.nonEmpty then Right(Body(chunks.map((ord, heading, text) => Body.Chunk(ord, heading, text))))
        else
          sql"SELECT ocr_markdown FROM sources WHERE citekey = $citekey"
            .query[Option[Body.Text]]
            .rows
            .map(_.headOption.flatten.fold(Body.empty)(Body.whole))
      }

  def citekeys(using ReadTx): Either[Problems, Vector[Citekey]] =
    sql"""SELECT citekey FROM sources ORDER BY citekey COLLATE "C"""".query[Citekey].rows

  def aliases(using ReadTx): Either[Problems, Vector[Source.Alias]] =
    sql"""SELECT alias, citekey FROM source_aliases ORDER BY alias COLLATE "C""""
      .query[(Citekey, Citekey)]
      .rows
      .map(_.map((former, current) => Source.Alias(former = former, current = current)))

  def renamed(former: Citekey)(using ReadTx): Either[Problems, Option[Citekey]] =
    sql"SELECT citekey FROM source_aliases WHERE alias = $former ORDER BY created_at DESC, citekey LIMIT 1"
      .query[Citekey]
      .rows
      .map(_.headOption)
