package com.histmersion
package operations.registry

import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.runtime.Response

import scala.caps.SharedCapability

trait Handlers[Op[_, _]] extends SharedCapability:
  def answer[I, O](operation: Op[I, O], input: I, principal: Principal): Either[Problems, O]
  def answerFrom[I, O](operation: Op[I, O], input: I, caller: Caller): Either[Problems, O] =
    answer(operation, input, caller.principal)

  def streamChunkSize: Response.ChunkSize =
    throw UnsupportedOperationException("the operation declares no streamed response")

  def stream[I, O](operation: Op[I, O], input: I, principal: Principal, response: Response^): Either[Problems, Unit] =
    throw UnsupportedOperationException("the operation declares no streamed response")
