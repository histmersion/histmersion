package com.histmersion
package operations.registry

import domain.kernel.principal.Principal
import domain.kernel.problem.Problems

import scala.caps.SharedCapability

trait Handlers[Op[_, _]] extends SharedCapability:
  def answer[I, O](operation: Op[I, O], input: I, principal: Principal): Either[Problems, O]
  def answerFrom[I, O](operation: Op[I, O], input: I, caller: Caller): Either[Problems, O] =
    answer(operation, input, caller.principal)
