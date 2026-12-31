package com.histmersion
package domain.catalogue.gazetteer.handlers

import api.catalogue.gazetteer.GazetteerOperations
import domain.catalogue.gazetteer.GazetteerControllers
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class GazetteerHandlers(controllers: GazetteerControllers^, authorizer: Authorizer)
    extends Handlers[GazetteerOperations]:
  def answer[I, O](operation: GazetteerOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: GazetteerOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case GazetteerOperations.Sources =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.sources()).flatten
      case GazetteerOperations.Init =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.init(input)).flatten
          )
      case GazetteerOperations.Load =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.load(input._1, input._2)).flatten
          )
      case GazetteerOperations.Fetch =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.fetch(input._1, input._2)).flatten
          )
      case GazetteerOperations.Import =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer
              .lend(Grant.CatalogueWrite, principal)(controllers.imported(input._1, input._2, input._3, input._4))
              .flatten
          )
      case GazetteerOperations.Rebuild =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.rebuild()).flatten
      case GazetteerOperations.BuildHierarchy =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.buildHierarchy()).flatten
          )
