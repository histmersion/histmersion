package com.histmersion
package api.jobs

import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class EventCandidatesReport(
    events: EventReports.Count,
    candidates: EventReports.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual
