package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaPlace(
    id: MediaPlace.Id,
    label: MediaPlace.Label,
    wikidata: Option[WikidataId] = None,
    lat: Option[Latitude] = None,
    lon: Option[Longitude] = None,
    period: Option[Period] = None,
    ids: Vector[(GazetteerRef.Scheme, GazetteerRef.Id)] = Vector.empty
) derives CanEqual

object MediaPlace:
  type Id = Id.T
  object Id extends Plugin.Value[String]
  type Label = Label.T
  object Label extends Plugin.Value[String]
