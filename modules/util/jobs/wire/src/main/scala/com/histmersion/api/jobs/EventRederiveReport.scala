package com.histmersion
package api.jobs

import api.kernel.WireConfig.given
import kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class EventRederiveReport(
    providers: Vector[EventReports.Provider],
    records: EventReports.Count,
    changed: EventReports.Count,
    updated: EventReports.Count,
    corrections: EventReports.Corrections,
    examples: Vector[EventReports.Text]
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

