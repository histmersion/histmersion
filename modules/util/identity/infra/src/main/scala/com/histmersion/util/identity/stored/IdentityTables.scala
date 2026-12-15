package com.histmersion
package util.identity.stored

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import util.database.Sql
import util.database.Sql.streamed

import com.augustnagro.magnum.sql

final class IdentityTables:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, IdentityTables.Report] =
    for
      origins <- sql"${OriginRow.selected} ORDER BY id".query[OriginRow].streamed(fetch)(_.map(_.origin).size.toLong)
      aliases <-
        sql"${AliasRow.selected} ORDER BY alias_uid".query[AliasRow].streamed(fetch)(_.map(_.alias).size.toLong)
      tombstones <-
        sql"${TombstoneRow.selected} ORDER BY uid".query[TombstoneRow].streamed(fetch)(_.map(_.tombstone).size.toLong)
      removedAliases <- sql"${RemovedAliasRow.selected} ORDER BY alias"
        .query[RemovedAliasRow]
        .streamed(fetch)(_.map(_.removed).size.toLong)
    yield IdentityTables.Report(
      origins = origins,
      aliases = aliases,
      tombstones = tombstones,
      removedAliases = removedAliases
    )

object IdentityTables:
  final case class Report(origins: Long, aliases: Long, tombstones: Long, removedAliases: Long)
