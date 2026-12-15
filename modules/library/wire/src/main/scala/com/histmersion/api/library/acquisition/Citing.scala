package com.histmersion
package api.library.acquisition

import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Citing(
    backend: Discovered.Text,
    count: Discovered.Count,
    doi: Option[Discovered.Doi],
    edgesAdded: Discovered.Count,
    followups: Vector[Citing.Followup],
    target: Discovered.Text
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Citing:
  type Influential = Influential.T
  object Influential extends Newtype[Boolean, Pure]

  final case class Followup(
      arxiv: Option[Discovered.Text],
      citedBy: Option[Discovered.Count],
      citekey: Option[Discovered.Citekey],
      contexts: Vector[Discovered.Text],
      doi: Option[Discovered.Doi],
      intents: Vector[Discovered.Text],
      isInfluential: Influential,
      proposedKind: Discovered.Text,
      title: Option[Discovered.Text],
      year: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
