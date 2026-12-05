package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.operation.{Command, Operation}
import com.histmersion.api.kernel.problem.Error
import sttp.model.StatusCode
import sttp.tapir.internal.{Params, ParamsAsAny}
import sttp.tapir.{Codec, DecodeResult, EndpointInput, EndpointIO, EndpointOutput, Mapping}

object Encoding:
  enum Decoded[+O] derives CanEqual:
    case Answered(value: O)
    case Refused(error: Error)
    case Garbled

  def call[I, O](operation: Operation[I, O], input: I): Option[Call] =
    val method = operation.endpoint.method.fold(Command.Method.Get)(Command.method)
    encode(operation.endpoint.input, ParamsAsAny(input), Call.to(method))

  def decoded[I, O](operation: Operation[I, O], status: Int, body: String): Decoded[O] =
    if status >= 200 && status < 300 then
      decode(operation.endpoint.output, status, body) match
        case DecodeResult.Value(params) => Decoded.Answered(params.asAny.asInstanceOf[O])
        case _                          => Decoded.Garbled
    else
      decode(operation.endpoint.errorOutput, status, body) match
        case DecodeResult.Value(params) => Decoded.Refused(params.asAny.asInstanceOf[(StatusCode, Error)]._2)
        case _                          => Decoded.Garbled

  private def encode(input: EndpointInput[?], params: Params, call: Call): Option[Call] = input match
    case EndpointInput.Pair(left, right, _, split) =>
      val (first, second) = split(params)
      encode(left, first, call).flatMap(encode(right, second, _))
    case EndpointIO.Pair(left, right, _, split) =>
      val (first, second) = split(params)
      encode(left, first, call).flatMap(encode(right, second, _))
    case EndpointInput.MappedPair(pair, mapping) =>
      encode(pair, ParamsAsAny(mapping.asInstanceOf[Mapping[Any, Any]].encode(params.asAny)), call)
    case EndpointIO.MappedPair(pair, mapping) =>
      encode(pair, ParamsAsAny(mapping.asInstanceOf[Mapping[Any, Any]].encode(params.asAny)), call)
    case EndpointInput.FixedMethod(_, _, _)     => Some(call)
    case EndpointInput.FixedPath(fixed, _, _)   => Some(call.segment(fixed))
    case EndpointInput.PathCapture(_, codec, _) => Some(call.segment(text(codec, params)))
    case EndpointInput.Query(name, _, codec, _) =>
      Some(call.parameters(name, codec.asInstanceOf[Codec[List[String], Any, ?]].encode(params.asAny)))
    case EndpointIO.Body(_, codec, _) => Some(call.carrying(text(codec, params)))
    case EndpointIO.Empty(_, _)       => Some(call)
    case _                            => None

  private def text(codec: Codec[?, ?, ?], params: Params): String =
    codec.asInstanceOf[Codec[String, Any, ?]].encode(params.asAny)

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
