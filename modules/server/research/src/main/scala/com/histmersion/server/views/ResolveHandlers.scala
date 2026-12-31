package com.histmersion
package server.views

import api.research.resolve.ResolveOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class ResolveHandlers(controllers: ResolveControllers, authorizer: Authorizer)
    extends Handlers[ResolveOperations]:
  def answer[I, O](operation: ResolveOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case ResolveOperations.Resolve =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.resolved(input)).flatten
