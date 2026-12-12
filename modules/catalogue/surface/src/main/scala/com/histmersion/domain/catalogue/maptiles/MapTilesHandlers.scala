package com.histmersion
package domain.catalogue.maptiles

import api.catalogue.maptiles.MapTilesOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.runtime.Live

final class MapTilesHandlers(controllers: Live[MapTilesControllers], authorizer: Authorizer)
    extends Handlers[MapTilesOperations]:
  def answer[I, O](operation: MapTilesOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case MapTilesOperations.Tile =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.current.tile(input)).flatten
