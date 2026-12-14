package com.histmersion
package util.identity.stored

import domain.kernel.entity.Id
import kernel.boundary.json.NewtypeJson.given
import util.identity.{Origin, Record, Tombstone}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class TombstoneLine(uid: Id[Record], kind: Record.Kind, origin: Id[Origin], deletedAt: Record.Time)
    derives KindlingsJsonValueCodec:
  def model: Tombstone =
    this.into[Tombstone].withFieldRenamed(_.uid, _.record).withFieldRenamed(_.deletedAt, _.deleted).transform

object TombstoneLine:
  def of(value: Tombstone): TombstoneLine =
    value.into[TombstoneLine].withFieldRenamed(_.record, _.uid).withFieldRenamed(_.deleted, _.deletedAt).transform
