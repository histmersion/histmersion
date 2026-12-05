package com.histmersion.api.kernel.operation

import com.histmersion.api.kernel.problem.Error
import sttp.model.StatusCode
import sttp.tapir.internal.{Params, ParamsAsAny}
import sttp.tapir.{Codec, DecodeResult, EndpointIO, EndpointOutput, Mapping}

enum Answer[+O] derives CanEqual:
  case Answered(value: O)
  case Refused(error: Error)
  case Garbled

object Answer:
  def of[I, O](operation: Operation[I, O], status: Int, body: String): Answer[O] =
    if status >= 200 && status < 300 then
      decode(operation.endpoint.output, status, body) match
        case DecodeResult.Value(params) => Answered(params.asAny.asInstanceOf[O])
        case _                          => Garbled
    else
      decode(operation.endpoint.errorOutput, status, body) match
        case DecodeResult.Value(params) => Refused(params.asAny.asInstanceOf[(StatusCode, Error)]._2)
        case _                          => Garbled

  private def decode(output: EndpointOutput[?], status: Int, body: String): DecodeResult[Params] = output match
    case EndpointOutput.Pair(left, right, combine, _) =>
      decode(left, status, body).flatMap(first => decode(right, status, body).map(second => combine(first, second)))
    case EndpointIO.Pair(left, right, combine, _) =>
      decode(left, status, body).flatMap(first => decode(right, status, body).map(second => combine(first, second)))
    case EndpointOutput.MappedPair(pair, mapping) =>
      decode(pair, status, body).flatMap(params =>
        mapping.asInstanceOf[Mapping[Any, Any]].decode(params.asAny).map(ParamsAsAny(_))
      )
    case EndpointIO.MappedPair(pair, mapping) =>
      decode(pair, status, body).flatMap(params =>
        mapping.asInstanceOf[Mapping[Any, Any]].decode(params.asAny).map(ParamsAsAny(_))
      )
    case EndpointIO.Body(_, codec, _) =>
      codec.asInstanceOf[Codec[String, Any, ?]].decode(body).map(ParamsAsAny(_))
    case EndpointIO.Empty(codec, _) => codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()).map(ParamsAsAny(_))
    case EndpointOutput.StatusCode(_, codec, _) =>
      codec.asInstanceOf[Codec[StatusCode, Any, ?]].decode(StatusCode(status)).map(ParamsAsAny(_))
    case EndpointOutput.FixedStatusCode(_, codec, _) =>
      codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()).map(ParamsAsAny(_))
    case _ => DecodeResult.Mismatch("a body, a status or nothing", "another output")
