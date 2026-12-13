package com.histmersion
package api.jobs

import api.kernel.WireConfig.given
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class EventRederiveReport(
    dryRun: EventReports.DryRun,
    providers: Vector[EventReports.Provider],
    records: EventReports.Count,
    changed: EventReports.Count,
    fromRaw: EventReports.Count,
    updated: EventReports.Count,
    before: Vector[EventReports.Precision],
    after: Vector[EventReports.Precision],
    offMap: EventReports.Count,
    examples: Vector[EventReports.Text],
    corrections: EventReports.Corrections
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual
