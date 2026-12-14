package com.histmersion
package operations.registry

import api.kernel.operation.Catalogue
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.runtime.{Request, Response}

import scala.caps.SharedCapability

trait Handlers[Op[_, _]] extends SharedCapability:
  def answer[I, O](operation: Op[I, O], input: I, principal: Principal): Either[Problems, O]
  def answerFrom[I, O](operation: Op[I, O], input: I, caller: Caller): Either[Problems, O] =
    answer(operation, input, caller.principal)
  def receive[I, O](operation: Op[I, O], input: I, principal: Principal, request: Request^): Either[Problems, O] =
    throw UnsupportedOperationException("the operation declares no streamed request")

  def streamChunkSize: Response.ChunkSize =
    throw UnsupportedOperationException("the operation declares no streamed response")

  def stream[I, O](operation: Op[I, O], input: I, principal: Principal, response: Response^): Either[Problems, Unit] =
    throw UnsupportedOperationException("the operation declares no streamed response")

object Handlers:
  def admitted[Op[_, _]](catalogue: Catalogue[Op], handlers: Handlers[Op]^, admission: Admission): Handlers[Op]^ =
    new Handlers[Op]:
      def answer[I, O](operation: Op[I, O], input: I, principal: Principal): Either[Problems, O] =
        admission(catalogue.operation(operation).id)(handlers.answer(operation, input, principal))

      override def answerFrom[I, O](operation: Op[I, O], input: I, caller: Caller): Either[Problems, O] =
        admission(catalogue.operation(operation).id)(handlers.answerFrom(operation, input, caller))
      override def receive[I, O](
          operation: Op[I, O],
          input: I,
          principal: Principal,
          request: Request^
      ): Either[Problems, O] =
        admission(catalogue.operation(operation).id)(handlers.receive(operation, input, principal, request))

      override def streamChunkSize: Response.ChunkSize = handlers.streamChunkSize

      override def stream[I, O](
          operation: Op[I, O],
          input: I,
          principal: Principal,
          response: Response^
      ): Either[Problems, Unit] =
        admission(catalogue.operation(operation).id)(handlers.stream(operation, input, principal, response))
