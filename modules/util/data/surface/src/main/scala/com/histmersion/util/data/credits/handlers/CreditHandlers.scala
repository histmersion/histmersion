package com.histmersion
package util.data.credits.handlers

import com.histmersion.api.data.credits.CreditOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers
import com.histmersion.util.data.credits.CreditControllers

final class CreditHandlers(controllers: CreditControllers, authorizer: Authorizer) extends Handlers[CreditOperations]:
  def answer[I, O](operation: CreditOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case CreditOperations.List => authorizer.lend(Grant.InstanceRead, principal)(controllers.list())
