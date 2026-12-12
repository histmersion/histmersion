package com.histmersion.util.identity.stored

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.database.Sql
import com.histmersion.util.database.Sql.streamed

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
