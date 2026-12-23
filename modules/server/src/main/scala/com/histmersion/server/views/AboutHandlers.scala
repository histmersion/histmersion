package com.histmersion
package server.views

import api.data.diagnostics.AboutOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class AboutHandlers(controllers: AboutControllers^, authorizer: Authorizer) extends Handlers[AboutOperations]:
  def answer[I, O](operation: AboutOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case AboutOperations.Read =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.about(Right(controllers.data())))
