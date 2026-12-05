package com.histmersion.domain.personal.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.principal.User
import com.histmersion.domain.personal.{Personal, ReadMark, Target}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.identity.{Origin, Record}

final case class ReadMarkRow(
    id: Id[ReadMark],
    owner: String,
    person: Option[Id[User]],
    kind: String,
    key: Target.Key,
    uid: Option[Id[Record]],
    shown: Option[Target.Label],
    read: Option[Personal.Time],
    opened: Option[Personal.Time],
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
) derives DbCodec:
  def columns: TargetColumns =
    TargetColumns(
      kind = kind,
      key = Some(key),
      uid = uid,
      latitude = None,
      longitude = None,
      zoom = None,
      start = None,
      end = None,
      state = None
    )

  def readMark: Either[Malformed, ReadMark] =
    StoredOwner(owner, person).owner.flatMap(mine =>
      columns.item.map(item =>
        ReadMark(
          id = id,
          owner = mine,
          item = item,
          shown = shown,
          read = read,
          opened = opened,
          origin = origin,
          created = created,
          updated = updated
        )
      )
    )

object ReadMarkRow:
  def columns: Frag =
    sql"""id, ${StoredOwner.columns}, target_kind, target_id, target_uid, target_label, read_at, opened_at, origin,
          created_at, updated_at"""

  def selected: Frag = sql"SELECT $columns FROM read_marks"
