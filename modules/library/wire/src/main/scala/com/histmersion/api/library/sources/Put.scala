package com.histmersion
package api.library.sources

import api.kernel.creator.Creation
import api.kernel.time.Year
import api.library.citations.Edge
import api.library.findings.Finding
import api.library.sources.Source.*
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Put(
    title: Title,
    authors: Option[Vector[Author]],
    doi: Option[Doi],
    year: Option[Year],
    venue: Option[Venue],
    status: Option[Status],
    topics: Option[Vector[Topic]],
    regions: Option[Vector[Region]],
    tags: Option[Vector[Tag]],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    summary: Option[Summary],
    body: Option[Scan],
    notes: Option[Notes],
    citedByCount: Option[Count],
    influentialCitations: Option[Count],
    provenance: Option[Provenance],
    calibreId: Option[CalibreId],
    findings: Option[Vector[Finding.Input]],
    edges: Option[Vector[Edge.Input]],
    createdBy: Option[Creation.By],
    via: Option[Creation.Via]
) derives KindlingsJsonValueCodec,
      KindlingsSchema
