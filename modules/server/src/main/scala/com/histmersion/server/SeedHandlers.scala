package com.histmersion
package server

import api.library.notes.SeedOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class SeedHandlers(controllers: SeedControllers, authorizer: Authorizer) extends Handlers[SeedOperations]:
  def answer[I, O](operation: SeedOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case SeedOperations.SeedNotes =>
        authorizer
          .lend(Grant.LibraryWrite, principal) {
            authorizer.lend(Grant.MediaWrite, principal)(controllers.seed(input)).flatten
          }
          .flatten
