package com.histmersion
package api.library.acquisition

import api.kernel.time.Year
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

sealed trait Requested

object Requested:
  final case class References(id: Discovered.Text, apply: Option[Cited.Apply]) extends Requested
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Followups(
      id: Discovered.Text,
      since: Option[Year],
      limit: Option[Discovered.Limit],
      apply: Option[Cited.Apply]
  ) extends Requested derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Assessment(id: Discovered.Text, apply: Option[Cited.Apply], forceStatus: Option[Assessed.Force])
      extends Requested derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Ingest(
      id: Discovered.Text,
      citekey: Option[Discovered.Citekey],
      arxiv: Option[Discovered.Text],
      refetch: Option[Ingested.Refetch],
      legalOnly: Option[Ingested.LegalOnly]
  ) extends Requested derives KindlingsJsonValueCodec, KindlingsSchema
