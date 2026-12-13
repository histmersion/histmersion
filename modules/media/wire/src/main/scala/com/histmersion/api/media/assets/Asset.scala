package com.histmersion
package api.media.assets

import api.kernel.WireConfig.given
import api.kernel.creator.Creation
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant
import java.util.UUID

final case class Asset(
    uid: Asset.Uid,
    revision: Asset.Revision,
    name: Asset.Name,
    mime: Asset.Mime,
    bytes: Asset.ByteCount,
    sha256: Asset.Sha256,
    width: Option[Asset.Width],
    height: Option[Asset.Height],
    kind: Option[Asset.Kind],
    caption: Option[Asset.Caption],
    license: Option[Asset.License],
    lat: Option[Asset.Latitude],
    lon: Option[Asset.Longitude],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    creator: Creation,
    createdAt: Option[Asset.At]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Asset:
  export Write.{Input, Patch}

  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]
  type Revision = Revision.T
  object Revision extends Newtype[Long, Pure]
  type Source = Source.T
  object Source extends Newtype[String, Pure]
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Mime = Mime.T
  object Mime extends Newtype[String, Pure]
  type ByteCount = ByteCount.T
  object ByteCount extends Newtype[Long, Pure]
  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]
  type Width = Width.T
  object Width extends Newtype[Int, Pure]
  type Height = Height.T
  object Height extends Newtype[Int, Pure]
  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]
  type License = License.T
  object License extends Newtype[String, Pure]
  type Latitude = Latitude.T
  object Latitude extends Newtype[Double, Pure]
  type Longitude = Longitude.T
  object Longitude extends Newtype[Double, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]
  type Base64 = Base64.T
  object Base64 extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("figure") case Figure
    @named("photo") case Photo
    @named("map") case Map
    @named("plan") case Plan
    @named("scan") case Scan

  final case class Info(
      name: Name,
      mime: Mime,
      bytes: ByteCount,
      sha256: Sha256,
      width: Option[Width],
      height: Option[Height]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Stored(citekey: Source, stored: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  object Write:
    import api.kernel.WireConfig.Strict.given

    final case class Patch(
        revision: Revision,
        kind: Option[Option[Kind]],
        caption: Option[Option[Caption]],
        license: Option[Option[License]],
        lat: Option[Option[Latitude]],
        lon: Option[Option[Longitude]],
        periodStart: Option[Option[Year]],
        periodEnd: Option[Option[Year]]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Input(
        name: Name,
        mime: Mime,
        base64: Base64,
        width: Option[Width],
        height: Option[Height],
        sha256: Option[Sha256]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema
