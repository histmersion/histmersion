package com.histmersion
package domain.catalogue.events

import api.catalogue.events.EventsOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class EventsHandlers(controllers: EventsControllers, authorizer: Authorizer) extends Handlers[EventsOperations]:
  def answer[I, O](operation: EventsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case EventsOperations.Events =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.list(input)).flatten
      case EventsOperations.Show =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.show(input)).flatten
      case EventsOperations.Geo =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.geo(input)).flatten
      case EventsOperations.Corrections =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(controllers.corrections(input._1, input._2, input._3, input._4))
          .flatten
      case EventsOperations.Catalogues =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.catalogues()).flatten
      case EventsOperations.Leads =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.leads(input)).flatten
