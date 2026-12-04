package com.histmersion.api.kernel.operation

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.kernel.problem.Error
import com.histmersion.kernel.Newtype
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.StatusCode
import sttp.tapir.json.jsoniter.jsonBody
import sttp.tapir.{endpoint as anonymous, statusCode, EndpointIO, PublicEndpoint}

final case class Operation[I, O](
    id: Operation.Id,
    summary: Operation.Summary,
    surfaces: Surfaces,
    endpoint: PublicEndpoint[I, (StatusCode, Error), O, Any]
)

object Operation:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  def answering: PublicEndpoint[Unit, (StatusCode, Error), Unit, Any] =
    anonymous.errorOut(statusCode.and(json[Error]))

  def json[A](using codec: JsonValueCodec[A], schema: KindlingsSchema[A]): EndpointIO.Body[String, A] =
    jsonBody[A](using codec, schema.schema)
