package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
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
