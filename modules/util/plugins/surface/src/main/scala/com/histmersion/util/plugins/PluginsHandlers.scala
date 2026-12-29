package com.histmersion
package util.plugins

import api.plugins.PluginsOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class PluginsHandlers(controllers: PluginsControllers^, authorizer: Authorizer)
    extends Handlers[PluginsOperations]:
  def answer[I, O](operation: PluginsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case PluginsOperations.List => authorizer.lend(Grant.SettingsRead, principal)(controllers.list).flatten
