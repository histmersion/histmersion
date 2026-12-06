package com.histmersion.operations.registry

import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import scala.caps.SharedCapability

trait Handlers[Op[_, _]] extends SharedCapability:
  def answer[I, O](operation: Op[I, O], input: I, principal: Principal): Either[Problems, O]
