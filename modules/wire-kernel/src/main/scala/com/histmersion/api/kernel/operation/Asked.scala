package com.histmersion
package api.kernel.operation

import sttp.model.Header
import sttp.tapir.DecodeResult

final case class Asked(
    captures: Vector[String],
    parameters: Vector[(String, String)],
    body: Option[String],
    entity: Option[Input.Entity] = None,
    headers: Vector[Header] = Vector.empty
):
  def input[I, O](operation: Operation[I, O]): Option[I] =
    operation.exchange.input.read(this, captures.toList) match
      case DecodeResult.Value((input, Nil)) => Some(input)
      case _                                => None
