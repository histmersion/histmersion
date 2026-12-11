package com.histmersion
package domain.library

import api.library.query.QueryOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class QueryHandlers(controllers: QueryControllers, authorizer: Authorizer) extends Handlers[QueryOperations]:
  def answer[I, O](operation: QueryOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case QueryOperations.Run    => authorizer.lend(Grant.LibraryRead, principal)(controllers.run(input)).flatten
      case QueryOperations.Schema => authorizer.lend(Grant.LibraryRead, principal)(controllers.tables).flatten
