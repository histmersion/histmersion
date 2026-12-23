package com.histmersion
package domain.automation.autopilot

import api.automation.autopilot.AutopilotOperations
import domain.automation.agents.RunControllers
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}
import util.nonempty.NonEmptyVector

final class AutopilotHandlers(controllers: Option[AutopilotControllers], authorizer: Authorizer)
    extends Handlers[AutopilotOperations]:
  def answer[I, O](operation: AutopilotOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: AutopilotOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    def available: Either[Problems, AutopilotControllers] =
      controllers.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
    operation match
      case AutopilotOperations.ShowAutopilot =>
        authorizer.lend(Grant.ResearchRead, principal)(available.flatMap(_.shown)).flatten
      case AutopilotOperations.SetMode =>
        authorizer.lend(Grant.ResearchWrite, principal)(available.flatMap(_.chosen(input))).flatten
