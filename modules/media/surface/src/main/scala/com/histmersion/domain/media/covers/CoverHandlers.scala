package com.histmersion
package domain.media.covers

import api.media.covers.CoverOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

import scala.caps.SharedCapability

final class CoverHandlers(controllers: CoverControllers^, authorizer: Authorizer)
    extends Handlers[CoverOperations],
      SharedCapability:
  def answer[I, O](operation: CoverOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case CoverOperations.Put =>
        authorizer
          .lend(Grant.MediaWrite, principal)(
            controllers.upload(input, Creator.Unattributed(Creator.Surface.Rest))
          )
          .flatten
