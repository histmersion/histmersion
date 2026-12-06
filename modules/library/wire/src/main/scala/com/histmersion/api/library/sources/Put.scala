package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.Strict.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.citations.Edge
import com.histmersion.api.library.findings.Finding
import com.histmersion.api.library.sources.Source.*
import com.histmersion.kernel.boundary.json.NewtypeJson.given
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
    edges: Option[Vector[Edge.Input]]
) derives KindlingsJsonValueCodec,
      KindlingsSchema
