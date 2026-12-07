package com.histmersion.domain.catalogue.places

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.{rows, written}

final class PostgresPlaceSourceReferrer extends Place.SourceReferrer:
  def references(id: Place.Id)(using ReadTx): Either[Problems, Int] =
    sql"SELECT count(*)::int FROM finding_places WHERE place_id = $id".query[Int].rows.map(_.sum)

  def renamed(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Int] =
    sql"SELECT count(*)::int FROM finding_places WHERE place_id = $from OR place_id = $to"
      .query[Int]
      .rows
      .map(_.sum)

  def merged(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Int] =
    for
      moved <- sql"SELECT count(*)::int FROM finding_places WHERE place_id = $from".query[Int].rows.map(_.sum)
      _ = sql"UPDATE finding_places SET place_id = $into WHERE place_id = $from".update.written
    yield moved
