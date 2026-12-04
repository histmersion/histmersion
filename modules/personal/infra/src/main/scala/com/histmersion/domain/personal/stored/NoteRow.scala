package com.histmersion.domain.personal.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, Longitude}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.personal.{Note, Personal, Target}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}

final case class NoteRow(
    id: Id[Note],
    owner: Personal.Owner,
    kind: String,
    key: Option[Target.Key],
    uid: Option[Id[Record]],
    shown: Option[Target.Label],
    latitude: Option[Latitude],
    longitude: Option[Longitude],
    start: Option[Year],
    end: Option[Year],
    body: Note.Body,
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time,
    removed: Option[Personal.Time],
    creator: String
) derives DbCodec:
  def columns: TargetColumns =
    TargetColumns(
      kind = kind,
      key = key,
      uid = uid,
      latitude = latitude,
      longitude = longitude,
      zoom = None,
      start = start,
      end = end,
      state = None
    )

  def note: Either[Malformed, Note] =
    for
      target <- columns.target
      by <- StoredCreator.read(creator).toRight(Malformed.UnreadableCreator)
    yield Note(
      id = id,
      owner = owner,
      target = target,
      body = body,
      shown = shown,
      creator = by,
      origin = origin,
      created = created,
      updated = updated
    )

object NoteRow:
  def selected: Frag =
    sql"""SELECT id, user_id, target_kind, target_id, target_uid, target_label, lat, lon, period_start, period_end,
                 body, origin, created_at, updated_at, deleted_at, creator::text
            FROM notes"""
