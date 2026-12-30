package com.histmersion
package domain.personal.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.principal.User
import domain.kernel.time.Year
import domain.personal.{Bookmark, Personal, PersonalExchange, Target}
import domain.personal.stored.{BookmarkRow, Malformed, StoredOwner, TargetColumns}
import kernel.boundary.json.NewtypeJson.given
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class BookmarkLine(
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
    creator: StoredCreator
) derives KindlingsJsonValueCodec:
  def kept: Either[Malformed, PersonalExchange.Kept[Bookmark]] =
    this
      .into[BookmarkRow]
      .withFieldComputed(_.creator, line => writeToString(line.creator))
      .transform
      .bookmark
      .map(PersonalExchange.Kept(_, removed))

object BookmarkLine:
  def of(kept: PersonalExchange.Kept[Bookmark]): BookmarkLine =
    val owner = StoredOwner.of(kept.value.owner)
    TargetColumns
      .of(kept.value.target)
      .into[BookmarkLine]
      .withFieldConst(_.id, kept.value.id)
      .withFieldConst(_.owner, owner.text)
      .withFieldConst(_.person, owner.user)
      .withFieldConst(_.shown, kept.value.shown)
      .withFieldConst(_.label, kept.value.label)
      .withFieldConst(_.origin, kept.value.origin)
      .withFieldConst(_.created, kept.value.created)
      .withFieldConst(_.updated, kept.value.updated)
      .withFieldConst(_.removed, kept.removed)
      .withFieldConst(_.creator, StoredCreator.of(kept.value.creator))
      .transform
