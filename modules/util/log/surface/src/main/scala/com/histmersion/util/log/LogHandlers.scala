package com.histmersion
package util.log

import api.log.LogOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class LogHandlers(controllers: LogControllers, authorizer: Authorizer) extends Handlers[LogOperations]:
  def answer[I, O](operation: LogOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case LogOperations.Events => authorizer.lend(Grant.SettingsRead, principal)(controllers.events(input)).flatten
      case LogOperations.AroundProblem =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.problem(input)).flatten
