package com.histmersion
package domain.automation.agents.generation

import api.automation.agents.AgentOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class AgentHandlers(controllers: AgentTreeControllers^, authorizer: Authorizer) extends Handlers[AgentOperations]:
  def answer[I, O](operation: AgentOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: AgentOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case AgentOperations.Generate =>
        authorizer.lend(Grant.SettingsWrite, caller.principal)(controllers.generate(input)).flatten
