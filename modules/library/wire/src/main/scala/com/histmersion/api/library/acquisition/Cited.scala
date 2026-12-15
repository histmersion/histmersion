package com.histmersion
package api.library.acquisition

import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Cited(
    backend: Discovered.Text,
    count: Discovered.Count,
    doi: Option[Discovered.Doi],
    edgesAdded: Discovered.Count,
    references: Vector[Cited.Reference],
    resolved: Discovered.Count,
    target: Discovered.Text
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Cited:
  type Apply = Apply.T
  object Apply extends Newtype[Boolean, Pure]

  final case class Reference(
      authors: Vector[Discovered.Text],
      citekey: Option[Discovered.Citekey],
      doi: Option[Discovered.Doi],
      raw: Option[Discovered.Text],
      title: Option[Discovered.Text],
      year: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
