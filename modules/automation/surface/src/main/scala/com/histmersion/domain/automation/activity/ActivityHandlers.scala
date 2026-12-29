package com.histmersion
package domain.automation.activity

import api.automation.activity.ActivityOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class ActivityHandlers(controllers: ActivityControllers, authorizer: Authorizer)
    extends Handlers[ActivityOperations]:
  def answer[I, O](operation: ActivityOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case ActivityOperations.Page => authorizer.lend(Grant.ResearchRead, principal)(controllers.page(input)).flatten
