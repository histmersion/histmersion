package com.histmersion.util.plugins

import com.histmersion.api.plugins.PluginsOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class PluginsHandlers(controllers: PluginsControllers, authorizer: Authorizer)
    extends Handlers[PluginsOperations]:
  def answer[I, O](operation: PluginsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case PluginsOperations.List => authorizer.lend(Grant.InstanceRead, principal)(controllers.list)
