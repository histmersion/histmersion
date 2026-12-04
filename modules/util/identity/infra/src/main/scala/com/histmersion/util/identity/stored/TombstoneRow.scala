package com.histmersion.util.identity.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.identity.{Origin, Record, Tombstone}

final case class TombstoneRow(record: Id[Record], kind: Record.Kind, origin: Id[Origin], deleted: Record.Time)
    derives DbCodec:
  def tombstone: Tombstone = Tombstone(record = record, kind = kind, origin = origin, deleted = deleted)

object TombstoneRow:
  def selected: Frag = sql"SELECT uid, kind, origin, deleted_at FROM tombstones"
