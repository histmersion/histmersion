package com.histmersion
package api.automation.models

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class QuotaGuardInfo(source: QuotaGuardInfo.Source, rateLimits: Vector[QuotaGuardInfo.Window])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object QuotaGuardInfo:
  type Source = Source.T
  object Source extends Newtype[String, Pure]

  final case class Window(kind: QuotaInfo.Kind, percentUsed: QuotaInfo.Percent, resetsAt: Option[ModelsInfo.At])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Allow = Allow.T
  object Allow extends Newtype[Boolean, Pure]:
    def yes: Allow = carry(raw = true)
    def no: Allow = carry(raw = false)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    private[models] def of(text: String): Reason = carry(text)

  final case class Reply(allow: Allow, reason: Option[Reason], resetsAt: Option[ModelsInfo.At])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
