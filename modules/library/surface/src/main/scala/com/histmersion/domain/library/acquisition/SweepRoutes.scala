package com.histmersion
package domain.library.acquisition

import api.library.acquisition.SweepOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class SweepRoutes(controllers: SweepControllers, authorizer: Authorizer) extends Handlers[SweepOperations]:
  def answer[I, O](operation: SweepOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: SweepOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case SweepOperations.Run =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.LibraryWrite, caller.principal)(controllers.run(input, creator)).flatten
          )
