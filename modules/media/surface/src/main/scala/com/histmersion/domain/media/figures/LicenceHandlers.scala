package com.histmersion
package domain.media.figures

import api.kernel.operation.Surface
import api.media.figures.FigureOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class LicenceHandlers(controllers: LicenceControllers, authorizer: Authorizer) extends Handlers[FigureOperations]:
  def answer[I, O](operation: FigureOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller(principal, Surface.Rest))

  override def answerFrom[I, O](operation: FigureOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val surface = caller.surface match
      case Surface.Rest => Creator.Surface.Rest
      case Surface.Cli  => Creator.Surface.Cli
      case Surface.Mcp  => Creator.Surface.Mcp
    operation match
      case FigureOperations.FillLicences =>
        authorizer
          .lend(Grant.MediaWrite, caller.principal)(controllers.fill(input, Creator.Unattributed(surface)))
          .flatten
