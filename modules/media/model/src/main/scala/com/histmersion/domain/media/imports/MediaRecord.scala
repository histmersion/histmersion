package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.problem.Problem
import domain.kernel.rights.Attribution
import domain.kernel.time.Period
import domain.media.assets.{Asset, PictureTarget}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class MediaRecord(
    key: Asset.Key,
    title: MediaRecord.Title,
    page: Asset.Url,
    image: Option[Asset.Url],
    thumbnail: Option[Asset.Url],
    original: Option[Asset.Url],
    rights: Either[Problem, Attribution],
    geography: Vector[MediaRecord.Geography],
    period: Option[Period],
    ids: Vector[MediaRecord.ExternalId],
    withheld: Option[MediaRecord.Withheld]
)

object MediaRecord:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Withheld = Withheld.T
  object Withheld extends Newtype[String, Pure]

  final case class Geography(field: Geography.Field, place: Geography.Value):
    def key: Option[Geocode.Key] = Geography.Value.key(place)

  object Geography:
    type Field = Field.T
    object Field extends Newtype[String, Pure]:
      private[imports] def text(field: Field): String = unwrap(field)

    type Value = Value.T
    object Value extends Newtype[String, Pure]:
      private[imports] def text(place: Value): String = unwrap(place).trim
      private[imports] def key(place: Value): Option[Geocode.Key] =
        val text = unwrap(place).toLowerCase(Locale.ROOT)
        val uncertain =
          Vector("?", "probably", "possibly", "perhaps", "said to be", "attributed", "likely", "uncertain")
        Option.when(text.trim.nonEmpty && !uncertain.exists(text.contains))(
          Geocode.Key.ofLabel(Place.Label.lift.carried(place))
        )

  final case class ExternalId(scheme: ExternalId.Scheme, id: ExternalId.Id)

  object ExternalId:
    def ofPlace(place: PictureTarget.Id): Option[ExternalId] = Id.owned(Id.lift.carried(place))

    type Scheme = Scheme.T
    object Scheme extends Newtype[String, Pure]
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[ExternalId] def owned(key: Id): Option[ExternalId] =
        val text = unwrap(key).trim
        if text.matches("pleiades_[0-9]+") then Some(ExternalId(Scheme("pleiades"), carry(text.drop(9))))
        else if text.matches("geonames_[0-9]+") then Some(ExternalId(Scheme("geonames"), carry(text.drop(9))))
        else if text.matches("wikidata_[qQ][1-9][0-9]*") then
          Some(ExternalId(Scheme("wikidata"), carry(text.drop(9).toUpperCase(Locale.ROOT))))
        else None
