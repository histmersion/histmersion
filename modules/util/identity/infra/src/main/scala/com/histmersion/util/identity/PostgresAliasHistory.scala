package com.histmersion
package util.identity

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.database.Sql.rows
import util.identity.stored.AliasRow

import com.augustnagro.magnum.sql

final class PostgresAliasHistory extends Alias.History.Repository:
  def redirects(record: Id[Record])(using ReadTx): Either[Problems, Vector[Alias]] =
    sql"${AliasRow.selected} WHERE alias_uid = $record OR uid = $record ORDER BY alias_uid"
      .query[AliasRow]
      .rows
      .map(_.map(_.alias))

  def counts(merges: Set[Id[Alias.Merge]])(using ReadTx): Either[Problems, Map[Id[Alias.Merge], Alias.Count]] =
    val selected = merges.toVector.sortWith(_.precedes(_))
    sql"SELECT merge_id, count(*)::int FROM uid_aliases WHERE merge_id = ANY($selected::uuid[]) GROUP BY merge_id ORDER BY merge_id"
      .query[(Id[Alias.Merge], Alias.Count)]
      .rows
      .map(_.toMap)
