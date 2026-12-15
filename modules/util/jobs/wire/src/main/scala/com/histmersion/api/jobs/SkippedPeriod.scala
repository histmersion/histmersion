package com.histmersion
package api.jobs

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class SkippedPeriod(
    detail: SkippedPeriod.Detail,
    id: SkippedPeriod.Id,
    label: SkippedPeriod.Label,
    reason: SkippedPeriod.Reason
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object SkippedPeriod:
  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]
