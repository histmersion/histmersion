package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaEvent(
    id: MediaEvent.Id,
    label: MediaEvent.Label,
    wikidata: Option[WikidataId] = None,
    period: Option[Period] = None
) derives CanEqual

object MediaEvent:
  type Id = Id.T
  object Id extends Plugin.Value[String]
  type Label = Label.T
  object Label extends Plugin.Value[String]
