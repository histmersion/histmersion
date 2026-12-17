package com.histmersion
package domain.automation.goals

import api.automation.goals.GoalOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class GoalHandlers(controllers: GoalControllers, authorizer: Authorizer) extends Handlers[GoalOperations]:
  def answer[I, O](operation: GoalOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: GoalOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case GoalOperations.ExportGoals =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(controllers.exported).flatten
