package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Write(
    changes: Vector[Change],
    version: Option[Page.Version],
    literalConsent: Write.LiteralConsent,
    reload: Write.Reload
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Write:
  type LiteralConsent = LiteralConsent.T
  object LiteralConsent extends Newtype[Boolean, Pure]

  type Reload = Reload.T
  object Reload extends Newtype[Boolean, Pure]
