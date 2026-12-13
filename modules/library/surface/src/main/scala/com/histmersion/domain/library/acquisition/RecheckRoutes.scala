package com.histmersion
package domain.library.acquisition

import api.library.acquisition.RecheckOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class RecheckRoutes(controllers: RecheckControllers, authorizer: Authorizer) extends Handlers[RecheckOperations]:
  def answer[I, O](operation: RecheckOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case RecheckOperations.Run => authorizer.lend(Grant.LibraryWrite, principal)(controllers.run(input)).flatten
