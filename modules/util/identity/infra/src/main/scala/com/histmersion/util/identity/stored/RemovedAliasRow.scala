package com.histmersion.util.identity.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.identity.{Alias, Origin, Record}

final case class RemovedAliasRow(name: Alias.Name, record: Id[Record], origin: Id[Origin], deleted: Record.Time)
    derives DbCodec:
  def removed: Alias.Removed = Alias.Removed(name = name, record = record, origin = origin, deleted = deleted)

object RemovedAliasRow:
  def selected: Frag = sql"SELECT alias, source_uid, origin, deleted_at FROM alias_tombstones"
