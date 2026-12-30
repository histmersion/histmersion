package com.histmersion
package domain.media.stored.exchange

import domain.kernel.entity.Id
import domain.media.MediaExchange
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, PictureTarget}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.identity.Record

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final case class DisplayLine(
    assetUid: Id[Record],
    targetType: DisplayLine.Word,
    targetId: PictureTarget.Id,
    role: DisplayLine.Word,
    property: Option[DisplayedPicture.Property],
    item: Option[DisplayedPicture.Item],
    rank: DisplayedPicture.Rank,
    basis: Option[DisplayedPicture.Basis],
    createdAt: Asset.Time
) derives KindlingsJsonValueCodec:
  def model: Option[MediaExchange.Display] =
    for
      known <- MediaRole.values.find(value => DisplayLine.Word.of(value) == role)
      target <- DisplayLine.Word.target(targetType, targetId)
    yield MediaExchange.Display(
      this
        .into[DisplayedPicture]
        .withFieldConst(_.asset, Id.lift[Asset].carried(assetUid))
        .withFieldConst(_.target, target)
        .withFieldConst(_.role, known)
        .transform,
      createdAt
    )

object DisplayLine:
  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    def of(role: MediaRole): Word = carry(role.word)
    def of(target: PictureTarget): Word = carry(target.word)
    def target(word: Word, id: PictureTarget.Id): Option[PictureTarget] = unwrap(word) match
      case "place"  => Some(PictureTarget.Place(id))
      case "event"  => Some(PictureTarget.Event(id))
      case "source" => Some(PictureTarget.Source(Asset.Source.lift.carried(id)))
      case _        => None

  def of(display: MediaExchange.Display): DisplayLine =
    display.picture
      .into[DisplayLine]
      .withFieldComputed(_.assetUid, value => Id.lift[Record].carried(value.asset))
      .withFieldComputed(_.targetType, value => Word.of(value.target))
      .withFieldComputed(_.targetId, _.target.key)
      .withFieldComputed(_.role, value => Word.of(value.role))
      .withFieldConst(_.createdAt, display.created)
      .transform
