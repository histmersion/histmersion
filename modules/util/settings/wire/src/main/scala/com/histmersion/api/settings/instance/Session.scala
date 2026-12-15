package com.histmersion
package api.settings.instance

import api.kernel.operation.Operation
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Session(
    principal: Session.Principal,
    permissions: Vector[Session.Name],
    operations: Vector[Operation.Id]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Session:
  enum Principal derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("local") case Local
    @named("person") case Person
    @named("anonymous") case Anonymous

  type Name = Name.T
  object Name extends Newtype[String, Pure]
