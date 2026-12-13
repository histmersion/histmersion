package com.histmersion
package api.media.pictures

import api.kernel.WireConfig.given
import api.kernel.time.Year
import api.media.assets.Asset
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Picture(
    uid: Asset.Uid,
    revision: Asset.Revision,
    name: Asset.Name,
    mime: Asset.Mime,
    bytes: Asset.ByteCount,
    citekey: Option[Asset.Source],
    provider: Option[Picture.Provider],
    providerKey: Option[Picture.Key],
    width: Option[Asset.Width],
    height: Option[Asset.Height],
    kind: Option[Asset.Kind],
    caption: Option[Asset.Caption],
    license: Option[Asset.License],
    licenseUrl: Option[Picture.Url],
    author: Option[Picture.Author],
    credit: Option[Picture.Credit],
    sourceUrl: Option[Picture.Url],
    originalUrl: Option[Picture.Url],
    retrievedAt: Option[Asset.At],
    thumbUrl: Option[Picture.Url],
    fileUrl: Picture.Url,
    targets: Vector[Picture.Target]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Picture:
  type Reference = Reference.T
  object Reference extends Newtype[String, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    def file(uid: Asset.Uid): Url = carry(s"/media/${uid.shown}/file")
    def thumbnail(uid: Asset.Uid): Url = carry(s"/media/${uid.shown}/thumb")
  type Author = Author.T
  object Author extends Newtype[String, Pure]
  type Credit = Credit.T
  object Credit extends Newtype[String, Pure]
  type Filter = Filter.T
  object Filter extends Newtype[String, Pure]
  type Words = Words.T
  object Words extends Newtype[String, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
  type Allowed = Allowed.T
  object Allowed extends Newtype[Boolean, Pure]

  final case class Page(total: Count, items: Vector[Picture], offset: Offset, next: Option[Offset])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Facet(key: Filter, n: Count, allowed: Allowed) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Facets(providers: Vector[Facet], licences: Vector[Facet])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Geo(
      citekey: Option[Asset.Source],
      assetName: Asset.Name,
      kind: Option[Asset.Kind],
      lat: Asset.Latitude,
      lon: Asset.Longitude,
      periodStart: Option[Year],
      periodEnd: Option[Year],
      caption: Option[Asset.Caption],
      uid: Asset.Uid,
      provider: Option[Provider],
      license: Option[Asset.License],
      credit: Option[Credit],
      thumbUrl: Option[Url],
      fileUrl: Option[Url],
      sourceUrl: Option[Url],
      licenseUrl: Option[Url],
      author: Option[Author]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum TargetType derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("place") case Place
    @named("event") case Event
    @named("source") case Source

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

  final case class Target(
      targetType: TargetType,
      targetId: Key,
      role: Role,
      property: Option[Target.Property],
      item: Option[Target.Item],
      basis: Option[Target.Basis]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Target:
    type Property = Property.T
    object Property extends Newtype[String, Pure]
    type Item = Item.T
    object Item extends Newtype[String, Pure]
    type Basis = Basis.T
    object Basis extends Newtype[String, Pure]
