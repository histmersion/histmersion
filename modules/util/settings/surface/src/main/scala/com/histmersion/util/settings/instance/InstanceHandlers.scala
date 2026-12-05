package com.histmersion.util.settings.instance

import com.histmersion.api.settings.instance.InstanceOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class InstanceHandlers(controllers: InstanceControllers, authorizer: Authorizer)
    extends Handlers[InstanceOperations]:
  def answer[I, O](operation: InstanceOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case InstanceOperations.Version  => authorizer.lend(Grant.InstanceRead, principal)(controllers.version)
      case InstanceOperations.Health   => authorizer.lend(Grant.InstanceRead, principal)(controllers.health)
      case InstanceOperations.Session  => authorizer.lend(Grant.InstanceRead, principal)(controllers.session)
      case InstanceOperations.About    => authorizer.lend(Grant.InstanceRead, principal)(controllers.about)
      case InstanceOperations.Config   => authorizer.lend(Grant.InstanceRead, principal)(controllers.config)
      case InstanceOperations.Commands => authorizer.lend(Grant.InstanceRead, principal)(controllers.commands)
