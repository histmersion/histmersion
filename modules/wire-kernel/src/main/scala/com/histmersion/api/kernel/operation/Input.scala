package com.histmersion
package api.kernel.operation

import sttp.model.{ContentTypeRange, Header}
import sttp.tapir.{
  emptyInput,
  oneOfBody as alternatives,
  stringToPath,
  DecodeResult,
  EndpointInput,
  EndpointIO,
  RawPart
}

import java.nio.ByteBuffer

final class Input[I] private (
    val endpoint: EndpointInput[I],
    private[operation] val read: (Asked, List[String]) -> DecodeResult[(I, List[String])],
    val write: I -> Input.Written,
    val transfer: Input.Transfer = Input.Transfer.Buffered
):
  def at(segments: String*): Input[I] =
    val fixed = segments.foldLeft[EndpointInput[Unit]](emptyInput)((input, segment) => input.and(segment))
    Input(
      fixed.and(endpoint),
      read,
      input =>
        val written = write(input)
        Input.Written(
          segments.toVector ++ written.segments,
          written.parameters,
          written.body,
          written.entity,
          written.headers
        )
      ,
      transfer
    )

  def followedBy(segments: String*): Input[I] =
    val fixed = segments.foldLeft[EndpointInput[Unit]](emptyInput)((input, segment) => input.and(segment))
    Input(
      endpoint.and(fixed),
      read,
      input =>
        val written = write(input)
        Input.Written(written.segments ++ segments, written.parameters, written.body, written.entity, written.headers)
      ,
      transfer
    )

  def map[J](decode: I -> J)(encode: J -> I): Input[J] =
    Input(
      endpoint.map(decode)(encode),
      (asked, captures) => read(asked, captures).map((input, rest) => (decode(input), rest)),
      input => write(encode(input)),
      transfer
    )

  def uploaded: Input[I] = Input(endpoint, read, write, Input.Transfer.Streamed)

object Input:
  enum Transfer derives CanEqual:
    case Buffered, Streamed
  final case class Written(
      segments: Vector[String],
      parameters: Vector[(String, String)],
      body: Option[String],
      entity: Option[Entity] = None,
      headers: Vector[Header] = Vector.empty
  )

  enum Entity:
    case Binary(bytes: Vector[Byte])
    case Multipart(parts: Seq[RawPart])

  final class Body[A] private[Input] (
      val endpoint: EndpointIO.Body[?, A],
      private[Input] val receive: Entity -> Option[DecodeResult[A]],
      private[Input] val send: A -> Entity
  )

  def binary[A](body: EndpointIO.Body[ByteBuffer, A]): Body[A] =
    Body(
      body,
      {
        case Entity.Binary(bytes) => Some(body.codec.decode(ByteBuffer.wrap(bytes.toArray)))
        case _                    => None
      },
      value =>
        val buffer = body.codec.encode(value)
        Entity.Binary(Vector.tabulate(buffer.remaining())(index => buffer.get(buffer.position() + index)))
    )

  def multipart[A](body: EndpointIO.Body[Seq[RawPart], A]): Body[A] =
    Body(
      body,
      {
        case Entity.Multipart(parts) => Some(body.codec.decode(parts))
        case _                       => None
      },
      value => Entity.Multipart(body.codec.encode(value))
    )

  def oneOfBody[A](first: (ContentTypeRange, Body[A]), others: (ContentTypeRange, Body[A])*): Input[A] =
    val bodies = first +: others.toVector
    Input(
      alternatives(first._1 -> first._2.endpoint, others.map((range, body) => range -> body.endpoint)*),
      (asked, captures) =>
        asked.entity.fold[DecodeResult[(A, List[String])]](DecodeResult.Missing) { entity =>
          bodies.iterator
            .flatMap((_, body) => body.receive(entity))
            .nextOption()
            .getOrElse(DecodeResult.Mismatch("declared body", "unsupported body"))
            .map(value => (value, captures))
        },
      value => Written(Vector.empty, Vector.empty, None, Some(first._2.send(value)))
    )

  def empty: Input[Unit] =
    Input(
      emptyInput,
      (_, captures) => DecodeResult.Value(((), captures)),
      _ => Written(Vector.empty, Vector.empty, None)
    )

  def capture[A](input: EndpointInput.PathCapture[A]): Input[A] =
    Input(
      input,
      (_, captures) =>
        captures match
          case text :: rest => input.codec.decode(text).map(value => (value, rest))
          case Nil          => DecodeResult.Missing
      ,
      value => Written(Vector(input.codec.encode(value)), Vector.empty, None)
    )

  def query[A](input: EndpointInput.Query[A]): Input[A] =
    Input(
      input,
      (asked, captures) =>
        input.codec
          .decode(asked.parameters.collect { case (name, value) if name == input.name => value }.toList)
          .map(value => (value, captures)),
      value => Written(Vector.empty, input.codec.encode(value).map(input.name -> _).toVector, None)
    )

  def header[A](input: EndpointIO.Header[A]): Input[A] =
    Input(
      input,
      (asked, captures) =>
        input.codec.decode(asked.headers.filter(_.is(input.name)).map(_.value).toList).map(value => (value, captures)),
      value =>
        Written(
          Vector.empty,
          Vector.empty,
          None,
          headers = input.codec.encode(value).map(text => Header(input.name, text)).toVector
        )
    )

  def body[A](input: EndpointIO.Body[String, A]): Input[A] =
    Input(
      input,
      (asked, captures) =>
        asked.body.fold[DecodeResult[(A, List[String])]](DecodeResult.Missing)(text =>
          input.codec.decode(text).map(value => (value, captures))
        ),
      value => Written(Vector.empty, Vector.empty, Some(input.codec.encode(value)))
    )

  def pair[A, B](first: Input[A], second: Input[B]): Input[(A, B)] =
    Input(
      first.endpoint.and(second.endpoint),
      (asked, captures) =>
        first
          .read(asked, captures)
          .flatMap((a, rest) => second.read(asked, rest).map((b, remaining) => ((a, b), remaining))),
      (a, b) =>
        val left = first.write(a)
        val right = second.write(b)
        Written(
          left.segments ++ right.segments,
          left.parameters ++ right.parameters,
          right.body.orElse(left.body),
          right.entity.orElse(left.entity),
          left.headers ++ right.headers
        )
      ,
      if first.transfer == Transfer.Streamed || second.transfer == Transfer.Streamed then Transfer.Streamed
      else Transfer.Buffered
    )

  def triple[A, B, C](first: Input[A], second: Input[B], third: Input[C]): Input[(A, B, C)] =
    pair(pair(first, second), third).map { case ((a, b), c) => (a, b, c) } { case (a, b, c) => ((a, b), c) }

  def quadruple[A, B, C, D](first: Input[A], second: Input[B], third: Input[C], fourth: Input[D]): Input[(A, B, C, D)] =
    pair(triple(first, second, third), fourth).map { case ((a, b, c), d) => (a, b, c, d) } { case (a, b, c, d) =>
      ((a, b, c), d)
    }

  def quintuple[A, B, C, D, E](
      first: Input[A],
      second: Input[B],
      third: Input[C],
      fourth: Input[D],
      fifth: Input[E]
  ): Input[(A, B, C, D, E)] =
    pair(quadruple(first, second, third, fourth), fifth).map { case ((a, b, c, d), e) => (a, b, c, d, e) } {
      case (a, b, c, d, e) => ((a, b, c, d), e)
    }

  def sextuple[A, B, C, D, E, F](
      first: Input[A],
      second: Input[B],
      third: Input[C],
      fourth: Input[D],
      fifth: Input[E],
      sixth: Input[F]
  ): Input[(A, B, C, D, E, F)] =
    pair(quadruple(first, second, third, fourth), pair(fifth, sixth)).map { case ((a, b, c, d), (e, f)) =>
      (a, b, c, d, e, f)
    } { case (a, b, c, d, e, f) => ((a, b, c, d), (e, f)) }
