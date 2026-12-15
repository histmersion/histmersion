package com.histmersion
package domain.media.covers

import api.kernel.operation.Surface
import api.media.covers.CoverOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

import scala.caps.SharedCapability

final class CoverHandlers(controllers: CoverControllers^, batches: CoversControllers^, authorizer: Authorizer)
    extends Handlers[CoverOperations],
      SharedCapability:
  def answer[I, O](operation: CoverOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller(principal, Surface.Rest))

  override def answerFrom[I, O](operation: CoverOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val creator = Creator.Unattributed(caller.surface match
      case Surface.Rest => Creator.Surface.Rest
      case Surface.Mcp  => Creator.Surface.Mcp
      case Surface.Cli  => Creator.Surface.Cli)
    operation match
      case CoverOperations.Put =>
        authorizer
          .lend(Grant.MediaWrite, caller.principal)(controllers.upload(input, creator))
          .flatten
      case CoverOperations.Run =>
        authorizer.lend(Grant.MediaWrite, caller.principal)(batches.run(input, creator)).flatten
      case CoverOperations.Start =>
        authorizer.lend(Grant.MediaWrite, caller.principal)(batches.start(input, creator)).flatten
