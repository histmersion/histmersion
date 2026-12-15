package com.histmersion
package api.jobs

import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class EventImportReport(
    provider: EventReports.Provider,
    licence: EventReports.Licence,
    citation: EventReports.Citation,
    dryRun: EventReports.DryRun,
    records: EventReports.Count,
    kept: EventReports.Count,
    created: EventReports.Count,
    merged: EventReports.Count,
    matched: EventReports.Count,
    updated: EventReports.Count,
    pending: EventReports.Count,
    failed: Vector[EventReports.Text],
    skipped: Vector[EventReports.Skipped],
    byKind: Vector[EventReports.ByKind],
    parts: EventReports.Count,
    requests: EventReports.Count,
    corrections: EventReports.Corrections,
    matchedEvents: Vector[EventReports.EventId]
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual
