package com.histmersion
package api.catalogue.events

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class CatalogueProvider(
    id: CatalogueProvider.Id,
    title: CatalogueProvider.Title,
    licence: CatalogueProvider.Licence,
    citation: CatalogueProvider.Citation,
    home: CatalogueProvider.Home
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object CatalogueProvider:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]
  type Citation = Citation.T
  object Citation extends Newtype[String, Pure]
  type Home = Home.T
  object Home extends Newtype[String, Pure]
