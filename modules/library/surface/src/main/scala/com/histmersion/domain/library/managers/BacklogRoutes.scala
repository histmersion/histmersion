package com.histmersion
package domain.library.managers

import api.library.acquisition.BacklogOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.workflows.AcquisitionSweep
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}
import util.nonempty.NonEmptyVector

final class BacklogRoutes(controllers: Option[BacklogControllers], authorizer: Authorizer)
    extends Handlers[BacklogOperations]:
  def answer[I, O](operation: BacklogOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: BacklogOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    def available: Either[Problems, BacklogControllers] =
      controllers.toRight(NonEmptyVector.one(AcquisitionSweep.Refused.BacklogUnavailable))
    operation match
      case BacklogOperations.RepairAcquire =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.LibraryWrite, caller.principal)(available.flatMap(_.repairAcquire(input, creator)))
              .flatten
          )
