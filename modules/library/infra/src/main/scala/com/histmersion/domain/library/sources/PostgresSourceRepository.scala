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

  def renamed(former: Citekey)(using ReadTx): Either[Problems, Option[Citekey]] =
    sql"SELECT citekey FROM source_aliases WHERE alias = $former ORDER BY created_at DESC, citekey LIMIT 1"
      .query[Citekey]
      .rows
      .map(_.headOption)
