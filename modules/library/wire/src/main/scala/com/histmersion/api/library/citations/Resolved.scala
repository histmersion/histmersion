package com.histmersion
package api.library.citations

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Resolved(resolved: Resolved.Count) derives KindlingsJsonValueCodec, KindlingsSchema

object Resolved:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
