package com.histmersion
package api.jobs

import api.kernel.WireConfig.given
import kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class EventCandidatesReport(
    events: EventReports.Count,
    computed: EventReports.Count,
    candidates: EventReports.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

