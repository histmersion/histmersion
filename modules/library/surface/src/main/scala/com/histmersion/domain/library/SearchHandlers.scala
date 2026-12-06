package com.histmersion.domain.library

import com.histmersion.api.library.search.SearchOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class SearchHandlers(controllers: SearchControllers, authorizer: Authorizer) extends Handlers[SearchOperations]:
  def answer[I, O](operation: SearchOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case SearchOperations.Sources =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.sources(input)).flatten
      case SearchOperations.Quick =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.quick(input._1, input._2)).flatten
      case SearchOperations.Feed =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.feed(input)).flatten
      case SearchOperations.Spots =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.spots(input)).flatten
      case SearchOperations.Labels =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.facets(input)).flatten
      case SearchOperations.Timeline =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.histogram(input)).flatten
