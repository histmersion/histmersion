package com.histmersion.domain.catalogue.gazetteer.handlers

import com.histmersion.domain.catalogue.gazetteer.GazetteerControllers

import com.histmersion.api.catalogue.gazetteer.GazetteerOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class GazetteerHandlers(controllers: GazetteerControllers^, authorizer: Authorizer)
    extends Handlers[GazetteerOperations]:
  def answer[I, O](operation: GazetteerOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case GazetteerOperations.Sources =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.sources()).flatten
      case GazetteerOperations.Init =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.init(input)).flatten
      case GazetteerOperations.Load =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.load(input._1, input._2)).flatten
      case GazetteerOperations.Fetch =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.fetch(input)).flatten
      case GazetteerOperations.Import =>
        authorizer
          .lend(Grant.CatalogueWrite, principal)(controllers.imported(input._1, input._2, input._3, input._4))
          .flatten
      case GazetteerOperations.Rebuild =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.rebuild()).flatten
      case GazetteerOperations.BuildHierarchy =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.buildHierarchy()).flatten
