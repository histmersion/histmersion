package com.histmersion
package domain.automation.agents

import api.automation.agents.AgentStateOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class AgentStateHandlers(controllers: AgentStateControllers, authorizer: Authorizer)
    extends Handlers[AgentStateOperations]:
  def answer[I, O](operation: AgentStateOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: AgentStateOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case AgentStateOperations.ListStates =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.list).flatten
      case AgentStateOperations.GetState =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.get(input)).flatten
      case AgentStateOperations.PutState =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.put(input._1, input._2)).flatten
      case AgentStateOperations.DeleteState =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.delete(input)).flatten
