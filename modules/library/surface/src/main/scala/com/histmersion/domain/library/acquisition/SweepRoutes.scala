package com.histmersion
package domain.library.acquisition

import api.library.acquisition.SweepOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class SweepRoutes(controllers: SweepControllers, authorizer: Authorizer) extends Handlers[SweepOperations]:
  def answer[I, O](operation: SweepOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case SweepOperations.Run => authorizer.lend(Grant.LibraryWrite, principal)(controllers.run(input)).flatten
