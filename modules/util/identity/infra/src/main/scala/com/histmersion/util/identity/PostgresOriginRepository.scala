package com.histmersion.util.identity

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.identity.stored.OriginRow

final class PostgresOriginRepository extends Origin.Repository:
  def here()(using ReadTx): Either[Problems, Option[Origin]] =
    sql"${OriginRow.selected}".query[OriginRow].rows.map(_.headOption.map(_.origin))
