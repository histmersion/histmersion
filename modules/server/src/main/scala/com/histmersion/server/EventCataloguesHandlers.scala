package com.histmersion
package server

import api.catalogue.events.EventCataloguesOperations
import domain.catalogue.events.EventsControllers
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.runtime.Live

final class EventCataloguesHandlers(controllers: Live[EventsControllers], authorizer: Authorizer)
    extends Handlers[EventCataloguesOperations]:
  def answer[I, O](operation: EventCataloguesOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case EventCataloguesOperations.List =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.current.catalogues()).flatten
