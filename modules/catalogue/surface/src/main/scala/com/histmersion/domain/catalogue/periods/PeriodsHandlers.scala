package com.histmersion.domain.catalogue.periods

import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class PeriodsHandlers(controllers: PeriodsControllers, authorizer: Authorizer)
    extends Handlers[PeriodsOperations]:
  def answer[I, O](operation: PeriodsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case PeriodsOperations.Search =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(controllers.search(input._1, input._2, from = input._3, to = input._4))
          .flatten
      case PeriodsOperations.Show =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.show(input)).flatten
      case PeriodsOperations.Seed =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.applySeed(input)).flatten
      case PeriodsOperations.Import =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.imported(input._1, input._2, input._3)).flatten
      case PeriodsOperations.Fetch =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.fetch(input._1, input._2)).flatten
