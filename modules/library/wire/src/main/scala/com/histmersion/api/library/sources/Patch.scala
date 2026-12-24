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
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Patch(
    metadata: Option[Patch.Metadata],
    summary: Option[Summary],
    body: Option[Scan],
    notes: Option[Notes],
    topics: Option[Vector[Topic]],
    regions: Option[Option[Vector[Region]]],
    period: Option[Option[Patch.Span]],
    tags: Option[Patch.Tags],
    findings: Option[Patch.Findings],
    edges: Option[Patch.Edges],
    ifUpdatedAt: Option[At],
    createdBy: Option[Creation.By],
    via: Option[Creation.Via]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Patch:
  final case class Metadata(
      title: Option[Option[Title]],
      authors: Option[Option[Vector[Author]]],
      year: Option[Option[Year]],
      venue: Option[Option[Venue]],
      doi: Option[Option[Doi]],
      status: Option[Option[Status]],
      provenance: Option[Option[Provenance]],
      calibreId: Option[Option[CalibreId]],
      clear: Option[Vector[Field]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Field derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("year") case Year
    @named("venue") case Venue
    @named("doi") case Doi
    @named("provenance") case Provenance
    @named("calibreId") case CalibreId

  final case class Span(start: Year, end: Year) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Tags(add: Option[Vector[Tag]], remove: Option[Vector[Tag]], replace: Option[Vector[Tag]])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Findings(
      add: Option[Vector[Finding.Input]],
      remove: Option[Vector[Finding.Id]],
      replace: Option[Vector[Finding.Input]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Edges(add: Option[Vector[Edge.Input]], remove: Option[Vector[Edge.Input]])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
