package com.histmersion.domain.personal

import com.histmersion.api.personal.PersonalOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class MarksHandlers(controllers: MarksControllers, authorizer: Authorizer) extends Handlers[PersonalOperations]:
  def answer[I, O](operation: PersonalOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case PersonalOperations.Bookmarks =>
        authorizer
          .lend(Grant.PersonalRead, principal)(controllers.bookmarks(input._1, input._2, input._3))
          .flatten
      case PersonalOperations.AddBookmark =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.addBookmark(input)).flatten
      case PersonalOperations.EditBookmark =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.editBookmark(input._1, input._2)).flatten
      case PersonalOperations.RemoveBookmark =>
        authorizer.lend(Grant.PersonalWrite, principal)(controllers.removeBookmark(input)).flatten
