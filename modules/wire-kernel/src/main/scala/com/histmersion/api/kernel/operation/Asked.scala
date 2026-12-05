package com.histmersion.api.kernel.operation

import sttp.tapir.internal.{Params, ParamsAsAny}
import sttp.tapir.{Codec, DecodeResult, EndpointInput, EndpointIO, Mapping}

final case class Asked(captures: Vector[String], parameters: Vector[(String, String)], body: Option[String]):
  def input[I, O](operation: Operation[I, O]): Option[I] =
    Asked.decode(operation.endpoint.input, this, captures.toList) match
      case DecodeResult.Value((params, Nil)) => Some(params.asAny.asInstanceOf[I])
      case _                                 => None

object Asked:
  private type Decoded = DecodeResult[(Params, List[String])]

  private def decode(input: EndpointInput[?], asked: Asked, captures: List[String]): Decoded = input match
    case EndpointInput.Pair(left, right, combine, _) =>
      paired(left = left, right = right, combine = combine, asked = asked, captures = captures)
    case EndpointIO.Pair(left, right, combine, _) =>
      paired(left = left, right = right, combine = combine, asked = asked, captures = captures)
    case EndpointInput.MappedPair(pair, mapping) => mapped(pair, mapping, asked, captures)
    case EndpointIO.MappedPair(pair, mapping)    => mapped(pair, mapping, asked, captures)
    case EndpointInput.FixedMethod(_, codec, _)  => value(codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()), captures)
    case EndpointInput.FixedPath(_, codec, _)    => value(codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()), captures)
    case EndpointInput.PathCapture(_, codec, _)  =>
      captures match
        case text :: rest => value(codec.asInstanceOf[Codec[String, Any, ?]].decode(text), rest)
        case Nil          => DecodeResult.Missing
    case EndpointInput.Query(name, _, codec, _) =>
      val written = asked.parameters.collect { case (`name`, text) => text }.toList
      value(codec.asInstanceOf[Codec[List[String], Any, ?]].decode(written), captures)
    case EndpointIO.Body(_, codec, _) =>
      asked.body.fold[Decoded](DecodeResult.Missing)(text =>
        value(codec.asInstanceOf[Codec[String, Any, ?]].decode(text), captures)
      )
    case EndpointIO.Empty(codec, _) => value(codec.asInstanceOf[Codec[Unit, Any, ?]].decode(()), captures)
    case _                          => DecodeResult.Mismatch("a path, a query parameter or a body", "another input")

  private def paired(
      left: EndpointInput[?],
      right: EndpointInput[?],
      combine: (Params, Params) => Params,
      asked: Asked,
      captures: List[String]
  ): Decoded =
    decode(left, asked, captures).flatMap((first, afterFirst) =>
      decode(right, asked, afterFirst).map((second, afterSecond) => (combine(first, second), afterSecond))
    )

  private def mapped(pair: EndpointInput[?], mapping: Mapping[?, ?], asked: Asked, captures: List[String]): Decoded =
    decode(pair, asked, captures).flatMap((params, rest) =>
      mapping.asInstanceOf[Mapping[Any, Any]].decode(params.asAny).map(decoded => (ParamsAsAny(decoded), rest))
    )

  private def value(decoded: DecodeResult[Any], captures: List[String]): Decoded =
    decoded.map(decoded => (ParamsAsAny(decoded), captures))
