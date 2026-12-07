package com.histmersion.util.basemap.handlers

import com.histmersion.api.basemap.BasemapOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers
import com.histmersion.util.basemap.BasemapControllers

final class BasemapHandlers(controllers: BasemapControllers^, authorizer: Authorizer)
    extends Handlers[BasemapOperations]:
  def answer[I, O](operation: BasemapOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case BasemapOperations.Status =>
        authorizer.lend(Grant.InstanceRead, principal)(controllers.status()).flatten
      case BasemapOperations.Fetch =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.fetch(input)).flatten
      case BasemapOperations.Remove =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.remove(input)).flatten
      case BasemapOperations.Tile =>
        authorizer
          .lend(Grant.InstanceRead, principal)(
            controllers.tile(input._1, input._2, input._3, input._4, input._5, input._6)
          )
          .flatten
