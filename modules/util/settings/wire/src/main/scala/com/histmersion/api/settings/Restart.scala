package com.histmersion
package api.settings

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Restart(accepted: Restart.Accepted, notice: Restart.Notice)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Restart:
  type Accepted = Accepted.T
  object Accepted extends Newtype[Boolean, Pure]

  type Notice = Notice.T
  object Notice extends Newtype[String, Pure]
