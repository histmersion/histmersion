package com.histmersion
package domain.personal.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.principal.User
import domain.personal.{Personal, ReadMark, Target}
import domain.personal.stored.{Malformed, ReadMarkRow, StoredOwner, StoredTarget}
import kernel.boundary.json.NewtypeJson.given
import util.identity.{Origin, Record}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class ReadMarkLine(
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
) derives KindlingsJsonValueCodec:
  def mark: Either[Malformed, ReadMark] = this.into[ReadMarkRow].transform.readMark

object ReadMarkLine:
  def of(mark: ReadMark): ReadMarkLine =
    val owner = StoredOwner.of(mark.owner)
    mark
      .into[ReadMarkLine]
      .withFieldConst(_.owner, owner.text)
      .withFieldConst(_.person, owner.user)
      .withFieldConst(_.kind, StoredTarget.item(mark.item.kind).wire)
      .withFieldConst(_.key, mark.item.key)
      .withFieldConst(_.uid, mark.item.uid)
      .transform
