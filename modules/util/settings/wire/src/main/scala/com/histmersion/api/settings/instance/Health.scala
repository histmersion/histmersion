package com.histmersion
package api.settings.instance

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Health(
    status: Health.Status,
    db: Health.Database,
    schemaVersion: Option[Health.Version],
    converter: Option[Health.Converter],
    warnings: Vector[Health.Warning]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Health:
  enum Status derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("ok") case Ok
    @named("degraded") case Degraded

  enum Database derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("ok") case Ok
    @named("unreachable") case Unreachable

  type Version = Version.T
  object Version extends Newtype[String, Pure]

  type Converter = Converter.T
  object Converter extends Newtype[String, Pure]

  type Warning = Warning.T
  object Warning extends Newtype[String, Pure]
