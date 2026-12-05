package com.histmersion.domain.library

import com.histmersion.api.library.query.QueryOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class QueryHandlers(controllers: QueryControllers, authorizer: Authorizer) extends Handlers[QueryOperations]:
  def answer[I, O](operation: QueryOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case QueryOperations.Run    => authorizer.lend(Grant.LibraryRead, principal)(controllers.run(input)).flatten
      case QueryOperations.Schema => authorizer.lend(Grant.LibraryRead, principal)(controllers.tables).flatten
