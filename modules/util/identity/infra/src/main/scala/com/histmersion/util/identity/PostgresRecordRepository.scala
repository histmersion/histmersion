package com.histmersion.util.identity

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.UuidArrayDb.given
import com.histmersion.util.database.Sql.rows

final class PostgresRecordRepository extends Record.Repository:
  def fates(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Record.Fates] =
    val asked = uids.toVector
    for
      redirects <- sql"""WITH RECURSIVE followed(start, uid, hops) AS (
                            SELECT alias_uid, uid, 1 FROM uid_aliases WHERE alias_uid = ANY($asked::uuid[])
                            UNION ALL
                            SELECT followed.start, a.uid, followed.hops + 1
                              FROM followed JOIN uid_aliases a ON a.alias_uid = followed.uid
                             WHERE followed.hops < ${Record.Fates.hops})
                          SELECT DISTINCT ON (start) start, uid FROM followed ORDER BY start, hops DESC"""
        .query[(Id[Record], Id[Record])]
        .rows
      reached = (uids ++ redirects.map((_, last) => last)).toVector
      tombstones <- sql"SELECT uid, deleted_at FROM tombstones WHERE uid = ANY($reached::uuid[])"
        .query[(Id[Record], Referable.Removed)]
        .rows
    yield Record.Fates(redirects = redirects.toMap, tombstones = tombstones.toMap)
