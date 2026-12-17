package com.histmersion
package domain.catalogue.events

import api.catalogue.events.Event as WireEvent
import api.catalogue.events.EventsOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, Presentation, RequestedCreator}
import util.runtime.Live

final class EventsHandlers(
    controllers: Live[EventsControllers],
    writes: EventsControllers.Writes^,
    authorizer: Authorizer,
    presentation: Presentation[WireEvent.Entry] = Presentation.unchanged
) extends Handlers[EventsOperations]:
  def answer[I, O](operation: EventsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: EventsOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    val current = controllers.current
    operation match
      case EventsOperations.Events =>
        authorizer.lend(Grant.CatalogueRead, principal)(current.list(input)).flatten
      case EventsOperations.Show =>
        authorizer.lend(Grant.CatalogueRead, principal)(presentation.read(current.show(input))).flatten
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
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(presentation.write(current.put(input))).flatten
          )
      case EventsOperations.Patch =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(presentation.write(current.patch(input))).flatten
          )
      case EventsOperations.Rename =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(current.rename(input)).flatten
          )
      case EventsOperations.Delete =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(current.delete(input)).flatten
          )
      case EventsOperations.Import =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(current.importJob(input, writes)).flatten
          )
      case EventsOperations.Rederive =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(current.rederiveJob(input, writes)).flatten
          )
      case EventsOperations.Candidates =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(current.candidatesJob(input, writes)).flatten
          )
