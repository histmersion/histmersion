package com.histmersion
package domain.catalogue.periods

import api.catalogue.periods.PeriodsOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class PeriodsHandlers(controllers: PeriodsControllers, authorizer: Authorizer)
    extends Handlers[PeriodsOperations]:
  def answer[I, O](operation: PeriodsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: PeriodsOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case PeriodsOperations.Search =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(controllers.search(input._1, input._2, from = input._3, to = input._4))
          .flatten
      case PeriodsOperations.Show =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.show(input)).flatten
      case PeriodsOperations.Seed =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.applySeed(input)).flatten
          )
      case PeriodsOperations.Import =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.imported(input._1, input._2, input._3)).flatten
          )
      case PeriodsOperations.Fetch =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.fetch(input._1, input._2)).flatten
          )
