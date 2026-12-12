package com.histmersion.domain.library.acquisition

import com.histmersion.api.library.acquisition.DiscoveryOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers as OperationHandlers

final class Handlers(controllers: DiscoveryControllers^, authorizer: Authorizer)
    extends OperationHandlers[DiscoveryOperations]:
  def answer[I, O](operation: DiscoveryOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case DiscoveryOperations.Discover =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.discover(input)).flatten
      case DiscoveryOperations.Meta => authorizer.lend(Grant.LibraryRead, principal)(controllers.meta(input)).flatten
      case DiscoveryOperations.Wikirefs =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.wikirefs(input)).flatten
      case DiscoveryOperations.References =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.references(input)).flatten
      case DiscoveryOperations.Followups =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.followups(input)).flatten
      case DiscoveryOperations.Assess =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.assess(input)).flatten
      case DiscoveryOperations.Retractions =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.retractions()).flatten
      case DiscoveryOperations.Refresh =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.refresh()).flatten
