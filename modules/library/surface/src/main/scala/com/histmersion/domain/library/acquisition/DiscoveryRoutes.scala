package com.histmersion
package domain.library.acquisition

import api.library.acquisition.DiscoveryOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class DiscoveryRoutes(controllers: DiscoveryControllers^, authorizer: Authorizer)
    extends Handlers[DiscoveryOperations]:
  def answer[I, O](operation: DiscoveryOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: DiscoveryOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case DiscoveryOperations.Discover =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.discover(input)).flatten
      case DiscoveryOperations.Meta => authorizer.lend(Grant.LibraryRead, principal)(controllers.meta(input)).flatten
      case DiscoveryOperations.Wikirefs =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.wikirefs(input)).flatten
      case DiscoveryOperations.References =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.references(input)).flatten
          )
      case DiscoveryOperations.Followups =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.followups(input)).flatten
          )
      case DiscoveryOperations.Assess =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.LibraryWrite, principal)(controllers.assess(input)).flatten
          )
      case DiscoveryOperations.Retractions =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.retractions()).flatten
      case DiscoveryOperations.Refresh =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.refresh()).flatten
