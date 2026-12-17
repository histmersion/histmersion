package com.histmersion
package domain.media.figures

import api.media.figures.FigureOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class LicenceHandlers(controllers: LicenceControllers, authorizer: Authorizer) extends Handlers[FigureOperations]:
  def answer[I, O](operation: FigureOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: FigureOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case FigureOperations.FillLicences =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.fill(input, creator)).flatten
          )
