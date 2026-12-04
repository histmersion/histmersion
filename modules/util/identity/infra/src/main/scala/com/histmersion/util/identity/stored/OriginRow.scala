package com.histmersion.util.identity.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.identity.{Origin, Record}

final case class OriginRow(id: Id[Origin], label: Option[Origin.Label], created: Record.Time) derives DbCodec:
  def origin: Origin = Origin(id = id, label = label, created = created)

object OriginRow:
  def selected: Frag = sql"SELECT id, label, created_at FROM instance"
