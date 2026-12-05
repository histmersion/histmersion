package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.operation.{Command, Operation}
import sttp.tapir.internal.{Params, ParamsAsAny}
import sttp.tapir.{Codec, EndpointInput, EndpointIO, Mapping}

object Encoding:
  def call[I, O](operation: Operation[I, O], input: I): Option[Call] =
    val method = operation.endpoint.method.fold(Command.Method.Get)(Command.method)
    encode(operation.endpoint.input, ParamsAsAny(input), Call.to(method))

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
