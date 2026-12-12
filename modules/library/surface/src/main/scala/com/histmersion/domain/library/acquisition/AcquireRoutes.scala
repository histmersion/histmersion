package com.histmersion
package domain.library.acquisition

import api.library.acquisition.AcquireOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class AcquireRoutes(controllers: AcquireControllers^, authorizer: Authorizer) extends Handlers[AcquireOperations]:
  def answer[I, O](operation: AcquireOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case AcquireOperations.Ingest =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.ingest(input, Acquiring.Caller.Person)).flatten
      case AcquireOperations.AgentIngest =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.ingest(input, Acquiring.Caller.Agent)).flatten
