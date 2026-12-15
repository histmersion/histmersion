package com.histmersion
package domain.media.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.MediaExchange
import domain.media.links.AssetLink
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Kind}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class AssetLinkLine(
    uid: Id[Record],
    origin: Id[Origin],
    assetUid: Id[Record],
    relation: AssetLink.Relation.Word,
    targetType: AssetLink.Kind.Word,
    targetId: AssetLink.Key,
    targetUid: Option[Id[Record]],
    xywh: Option[AssetLink.Region],
    notes: Option[AssetLink.Notes],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def checked(line: Bundle.File.Lines): Either[Problems, Unit] =
    Either.cond(
      AssetLink.Relation.from(relation).nonEmpty && AssetLink.Kind.from(targetType).nonEmpty &&
        creator.forall(_.creator.nonEmpty),
      (),
      NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.AssetLink.entry, line))
    )

object AssetLinkLine:
  def of(value: MediaExchange.Link, target: Option[Id[Record]]): AssetLinkLine =
    value.prepared.input
      .into[AssetLinkLine]
      .withFieldConst(_.uid, Id.lift[Record].carried(value.prepared.uid))
      .withFieldConst(_.origin, value.prepared.provenance.origin)
      .withFieldConst(_.assetUid, value.asset)
      .withFieldComputed(_.relation, _.relation.word)
      .withFieldComputed(_.targetType, _.target.kind.word)
      .withFieldComputed(_.targetId, _.target.key)
      .withFieldConst(_.targetUid, target)
      .withFieldComputed(_.xywh, _.region)
      .withFieldConst(_.updatedAt, Bundle.Time.lift.carried(value.prepared.provenance.updated))
      .withFieldConst(_.rev, None)
      .withFieldConst(_.creator, Some(StoredCreator.of(value.prepared.provenance.creator)))
      .transform
