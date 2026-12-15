package com.histmersion
package api.library.sources

import api.library.Citekey
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Imported(
    imported: Imported.Count,
    failed: Vector[Imported.Failure],
    edgesResolved: Imported.Count,
    skipped: Vector[Citekey]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Imported:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Failure = Failure.T
  object Failure extends Newtype[String, Pure]
