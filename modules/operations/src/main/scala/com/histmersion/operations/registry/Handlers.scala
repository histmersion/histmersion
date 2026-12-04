package com.histmersion.operations.registry

import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems

trait Handlers[Op[_, _]]:
  def answer[I, O](operation: Op[I, O], input: I, principal: Principal): Either[Problems, O]
