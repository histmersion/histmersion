package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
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
