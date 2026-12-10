package com.histmersion.api.kernel.operation

import java.nio.charset.StandardCharsets
import sttp.model.{Header, StatusCode}
import sttp.tapir.{byteArrayBody, emptyOutput, statusCode, DecodeResult, EndpointIO, EndpointOutput}

final class Output[O] private (val endpoint: EndpointOutput[O], val read: Output.Reply -> DecodeResult[O]):
  def map[P](decode: O -> P)(encode: P -> O): Output[P] =
    Output(endpoint.map(decode)(encode), reply => read(reply).map(decode))

object Output:
  final case class Reply(status: StatusCode, headers: Vector[Header], body: Vector[Byte]):
    def text: String = new String(body.toArray, StandardCharsets.UTF_8)

  object Reply:
    def text(status: Int, body: String): Reply =
      Reply(StatusCode(status), Vector.empty, body.getBytes(StandardCharsets.UTF_8).toVector)

  def empty: Output[Unit] = Output(emptyOutput, _ => DecodeResult.Value(()))

  def body[A](output: EndpointIO.Body[String, A]): Output[A] = Output(output, reply => output.codec.decode(reply.text))

  def bytes: Output[Array[Byte]] = Output(byteArrayBody, reply => DecodeResult.Value(reply.body.toArray))

  def header[A](output: EndpointIO.Header[A]): Output[A] =
    Output(output, reply => output.codec.decode(reply.headers.filter(_.is(output.name)).map(_.value).toList))

  def status: Output[StatusCode] = Output(statusCode, reply => DecodeResult.Value(reply.status))

  def pair[A, B](first: Output[A], second: Output[B]): Output[(A, B)] =
    Output(
      first.endpoint.and(second.endpoint),
      reply => first.read(reply).flatMap(a => second.read(reply).map(b => (a, b)))
    )

  def triple[A, B, C](first: Output[A], second: Output[B], third: Output[C]): Output[(A, B, C)] =
    pair(pair(first, second), third).map { case ((a, b), c) => (a, b, c) } { case (a, b, c) => ((a, b), c) }

  def quadruple[A, B, C, D](
      first: Output[A],
      second: Output[B],
      third: Output[C],
      fourth: Output[D]
  ): Output[(A, B, C, D)] =
    pair(triple(first, second, third), fourth).map { case ((a, b, c), d) => (a, b, c, d) } { case (a, b, c, d) =>
      ((a, b, c), d)
    }

  def quintuple[A, B, C, D, E](
      first: Output[A],
      second: Output[B],
      third: Output[C],
      fourth: Output[D],
      fifth: Output[E]
  ): Output[(A, B, C, D, E)] =
    pair(quadruple(first, second, third, fourth), fifth).map { case ((a, b, c, d), e) => (a, b, c, d, e) } {
      case (a, b, c, d, e) => ((a, b, c, d), e)
    }
