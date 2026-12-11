package com.histmersion
package domain.catalogue.events

import api.catalogue.events.EventsOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.runtime.Live

final class EventsHandlers(controllers: Live[EventsControllers], authorizer: Authorizer)
    extends Handlers[EventsOperations]:
  def answer[I, O](operation: EventsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    val current = controllers.current
    operation match
      case EventsOperations.Events =>
        authorizer.lend(Grant.CatalogueRead, principal)(current.list(input)).flatten
      case EventsOperations.Show =>
        authorizer.lend(Grant.CatalogueRead, principal)(current.show(input)).flatten
      case EventsOperations.Geo =>
        authorizer.lend(Grant.CatalogueRead, principal)(current.geo(input)).flatten
      case EventsOperations.Corrections =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(current.corrections(input._1, input._2, input._3, input._4))
          .flatten
      case EventsOperations.Catalogues =>
        authorizer.lend(Grant.CatalogueRead, principal)(current.catalogues()).flatten
      case EventsOperations.Leads =>
        authorizer.lend(Grant.CatalogueRead, principal)(current.leads(input)).flatten
