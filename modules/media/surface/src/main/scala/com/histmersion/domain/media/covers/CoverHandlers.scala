package com.histmersion
package domain.media.covers

import api.media.covers.CoverOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

import scala.caps.SharedCapability

final class CoverHandlers(controllers: CoverControllers^, batches: CoversControllers^, authorizer: Authorizer)
    extends Handlers[CoverOperations],
      SharedCapability:
  def answer[I, O](operation: CoverOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: CoverOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case CoverOperations.Put =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.upload(input, creator)).flatten
          )
      case CoverOperations.Run =>
        RequestedCreator
          .of(caller)
          .flatMap(creator => authorizer.lend(Grant.MediaWrite, caller.principal)(batches.run(input, creator)).flatten)
      case CoverOperations.Start =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.MediaWrite, caller.principal)(batches.start(input, creator)).flatten
          )
