package com.histmersion.api.kernel.operation

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
import com.histmersion.api.kernel.problem.Error
import com.histmersion.kernel.Newtype
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.StatusCode
import sttp.tapir.json.jsoniter.jsonBody
import sttp.tapir.{endpoint as anonymous, statusCode, Codec, CodecFormat, DecodeResult, EndpointIO, PublicEndpoint}

final case class Operation[I, O](
    id: Operation.Id,
    summary: Operation.Summary,
    surfaces: Surfaces,
    exchange: Exchange[I, O]
):
  def endpoint: PublicEndpoint[I, (StatusCode, Error), O, Any] = exchange.endpoint

object Operation:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  type Guidance = Guidance.T
  object Guidance extends Newtype[String, Pure]

  final case class Requirement(id: Id, permission: Permission.Name)

  final case class Requirements(all: Vector[Requirement]):
    def callable(held: Set[Permission.Name]): Vector[Id] =
      all.filter(requirement => held.contains(requirement.permission)).map(_.id)

  def answering: PublicEndpoint[Unit, (StatusCode, Error), Unit, Any] =
    anonymous.errorOut(statusCode.and(json[Error]))

  def json[A](using codec: JsonValueCodec[A], schema: KindlingsSchema[A]): EndpointIO.Body[String, A] =
    jsonBody[A](using codec, schema.schema)

  def word[E](values: Seq[E])(using
      codec: JsonValueCodec[E],
      schema: KindlingsSchema[E]
  ): Codec[String, E, CodecFormat.TextPlain] =
    val named = values.map(value => spelled(value) -> value).toMap
    Codec.string
      .mapDecode(text =>
        named
          .get(text)
          .fold[DecodeResult[E]](DecodeResult.Mismatch(named.keys.toVector.sorted.mkString(", "), text))(
            DecodeResult.Value(_)
          )
      )(spelled)
      .schema(schema.schema)

  private def spelled[E](value: E)(using codec: JsonValueCodec[E]): String =
    writeToString(value).stripPrefix("\"").stripSuffix("\"")
