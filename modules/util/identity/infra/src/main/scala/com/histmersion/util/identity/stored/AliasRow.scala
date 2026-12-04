package com.histmersion.util.identity.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.identity.{Alias, Record}

final case class AliasRow(
    retired: Id[Record],
    current: Id[Record],
    kind: Record.Kind,
    merge: Option[Id[Alias.Merge]],
    created: Record.Time
) derives DbCodec:
  def alias: Alias = Alias(retired = retired, current = current, kind = kind, merge = merge, created = created)

object AliasRow:
  def selected: Frag = sql"SELECT alias_uid, uid, kind, merge_id, created_at FROM uid_aliases"
