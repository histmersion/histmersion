package com.histmersion
package api.settings

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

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
