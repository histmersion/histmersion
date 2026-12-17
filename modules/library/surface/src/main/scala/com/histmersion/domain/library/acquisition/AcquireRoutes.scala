package com.histmersion
package domain.library.acquisition

import api.library.acquisition.AcquireOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class AcquireRoutes(controllers: AcquireControllers^, authorizer: Authorizer) extends Handlers[AcquireOperations]:
  def answer[I, O](operation: AcquireOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: AcquireOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case AcquireOperations.Ingest =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.LibraryWrite, caller.principal)(controllers.ingest(input, Acquiring.Caller.Person, creator))
              .flatten
          )
      case AcquireOperations.AgentIngest =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.LibraryWrite, caller.principal)(controllers.ingest(input, Acquiring.Caller.Agent, creator))
              .flatten
          )
