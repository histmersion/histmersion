package com.histmersion
package api.catalogue.pictures

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

final case class CardPicture(
    uid: CardPicture.Uid,
    role: CardPicture.Role,
    url: CardPicture.Url,
    credit: CardPicture.Credit,
    license: Option[CardPicture.License],
    licenseUrl: Option[CardPicture.Url],
    sourceUrl: Option[CardPicture.Url],
    width: Option[CardPicture.Width],
    height: Option[CardPicture.Height]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object CardPicture:
  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Credit = Credit.T
  object Credit extends Newtype[String, Pure]
  type License = License.T
  object License extends Newtype[String, Pure]
  type Width = Width.T
  object Width extends Newtype[Int, Pure]
  type Height = Height.T
  object Height extends Newtype[Int, Pure]

  enum Role derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("image") case Image
    @named("aerial-view") case AerialView
    @named("plan") case Plan
    @named("locator-map") case LocatorMap
    @named("route-map") case RouteMap
    @named("depiction") case Depiction
    @named("object") case Object
    @named("map") case Map
    @named("cover") case Cover
    @named("illustration") case Illustration
