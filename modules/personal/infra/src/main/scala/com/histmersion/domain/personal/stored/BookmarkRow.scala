package com.histmersion.domain.personal.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, Longitude}
import com.histmersion.domain.kernel.principal.User
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.personal.{Bookmark, Personal, Target}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}

final case class BookmarkRow(
    id: Id[Bookmark],
    owner: String,
    person: Option[Id[User]],
    kind: String,
    key: Option[Target.Key],
    uid: Option[Id[Record]],
    shown: Option[Target.Label],
    latitude: Option[Latitude],
    longitude: Option[Longitude],
    zoom: Option[Target.Zoom],
    start: Option[Year],
    end: Option[Year],
    state: Option[Target.State],
    label: Option[Bookmark.Label],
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
      zoom = zoom,
      start = start,
      end = end,
      state = state
    )

  def bookmark: Either[Malformed, Bookmark] =
    for
      mine <- StoredOwner(owner, person).owner
      target <- columns.target
      by <- StoredCreator.read(creator).toRight(Malformed.UnreadableCreator)
    yield Bookmark(
      id = id,
      owner = mine,
      target = target,
      label = label,
      shown = shown,
      creator = by,
      origin = origin,
      created = created,
      updated = updated
    )

object BookmarkRow:
  def selected: Frag =
    sql"""SELECT id, ${StoredOwner.columns}, target_kind, target_id, target_uid, target_label, lat, lon, zoom, period_start,
                 period_end, view, label, origin, created_at, updated_at, deleted_at, creator::text
            FROM bookmarks"""
