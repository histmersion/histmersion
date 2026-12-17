package com.histmersion
package api.library.notes

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Seed(dir: Option[Seed.Dir], force: Option[Seed.Force]) derives KindlingsJsonValueCodec, KindlingsSchema

object Seed:
  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]

  type Force = Force.T
  object Force extends Newtype[Boolean, Pure]
