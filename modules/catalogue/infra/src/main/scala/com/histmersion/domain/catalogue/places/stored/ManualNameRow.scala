package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place

final case class ManualNameRow(
    placeId: Place.Id,
    label: Place.Label,
    name: String,
    lang: LangText
)

object ManualNameRow:
  type Tuple = (Place.Id, Place.Label, String, LangText)
  def fromTuple(tuple: Tuple): ManualNameRow =
    ManualNameRow(placeId = tuple._1, label = tuple._2, name = tuple._3, lang = tuple._4)
