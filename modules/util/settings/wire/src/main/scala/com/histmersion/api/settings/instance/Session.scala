package com.histmersion.api.settings.instance

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.Operation
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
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
