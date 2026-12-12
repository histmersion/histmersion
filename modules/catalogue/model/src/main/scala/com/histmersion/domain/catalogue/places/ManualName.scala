package com.histmersion.domain.catalogue.places

final case class ManualName(
    placeId: Place.Id,
    label: Place.Label,
    name: Place.Name.Value,
    lang: Option[Place.Name.Lang]
)
