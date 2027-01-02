package com.histmersion
package domain.automation.floor

import api.automation.floor.FloorOperations
import domain.automation.agents.RunControllers
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}
import util.nonempty.NonEmptyVector

final class FloorHandlers(controllers: Option[FloorControllers], authorizer: Authorizer)
    extends Handlers[FloorOperations]:
  def answer[I, O](operation: FloorOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: FloorOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    def available: Either[Problems, FloorControllers] =
      controllers.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
    operation match
      case FloorOperations.ShowFloor =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(available.flatMap(_.floor)).flatten
