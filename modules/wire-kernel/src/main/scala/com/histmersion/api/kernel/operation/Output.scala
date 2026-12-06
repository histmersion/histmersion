package com.histmersion.api.kernel.operation

import sttp.tapir.{emptyOutput, DecodeResult, EndpointIO, EndpointOutput}

final class Output[O] private (val endpoint: EndpointOutput[O], val read: (Int, String) -> DecodeResult[O])

object Output:
  def empty: Output[Unit] = Output(emptyOutput, (_, _) => DecodeResult.Value(()))

  def body[A](output: EndpointIO.Body[String, A]): Output[A] = Output(output, (_, body) => output.codec.decode(body))
