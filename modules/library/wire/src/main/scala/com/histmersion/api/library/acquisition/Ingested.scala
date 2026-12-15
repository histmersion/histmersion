package com.histmersion
package api.library.acquisition

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Ingested(
    assessment: Option[Assessed],
    citekey: Discovered.Citekey,
    created: Ingested.Created,
    doi: Option[Discovered.Doi],
    dropIn: Option[Discovered.Text],
    edgesAdded: Discovered.Count,
    pdf: Option[Ingested.Pdf],
    steps: Vector[Ingested.Step],
    title: Option[Discovered.Text]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Ingested:
  type Created = Created.T
  object Created extends Newtype[Boolean, Pure]
  type Ok = Ok.T
  object Ok extends Newtype[Boolean, Pure]
  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]
  type Refetch = Refetch.T
  object Refetch extends Newtype[Boolean, Pure]
  type LegalOnly = LegalOnly.T
  object LegalOnly extends Newtype[Boolean, Pure]

  final case class Pdf(bytes: Bytes, source: Discovered.Text, url: Option[Discovered.Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Step(detail: Discovered.Text, ok: Ok, step: Discovered.Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
