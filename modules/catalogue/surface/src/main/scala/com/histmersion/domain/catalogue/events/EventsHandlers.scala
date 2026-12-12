package com.histmersion
package domain.catalogue.events

import api.catalogue.events.EventsOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.runtime.Live

final class EventsHandlers(
    controllers: Live[EventsControllers],
    writes: EventsControllers.Writes^,
    authorizer: Authorizer
) extends Handlers[EventsOperations]:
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
      case EventsOperations.Put =>
        authorizer.lend(Grant.CatalogueWrite, principal)(current.put(input)).flatten
      case EventsOperations.Patch =>
        authorizer.lend(Grant.CatalogueWrite, principal)(current.patch(input)).flatten
      case EventsOperations.Rename =>
        authorizer.lend(Grant.CatalogueWrite, principal)(current.rename(input)).flatten
      case EventsOperations.Delete =>
        authorizer.lend(Grant.CatalogueWrite, principal)(current.delete(input)).flatten
      case EventsOperations.Import =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(
            authorizer.lend(Grant.CatalogueWrite, principal)(current.importJob(input, writes)).flatten
          )
          .flatten
      case EventsOperations.Rederive =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(
            authorizer.lend(Grant.CatalogueWrite, principal)(current.rederiveJob(input, writes)).flatten
          )
          .flatten
      case EventsOperations.Candidates =>
        authorizer.lend(Grant.CatalogueWrite, principal)(current.candidatesJob(input, writes)).flatten
