package com.histmersion
package domain.media.imports

import api.media.imports.ImportOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class ImportHandlers(controllers: ImportsControllers^, authorizer: Authorizer) extends Handlers[ImportOperations]:
  def answer[I, O](operation: ImportOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: ImportOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case ImportOperations.Providers => authorizer.lend(Grant.MediaRead, caller.principal)(controllers.list).flatten
      case ImportOperations.Run       =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.run(input, creator)).flatten
          )
      case ImportOperations.Start =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.start(input, creator)).flatten
          )
