package com.histmersion
package domain.automation.approvals

import api.automation.approvals.ApprovalOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class ApprovalHandlers(controllers: ApprovalControllers, authorizer: Authorizer)
    extends Handlers[ApprovalOperations]:
  def answer[I, O](operation: ApprovalOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: ApprovalOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case ApprovalOperations.ListApprovals =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(controllers.list(input)).flatten
      case ApprovalOperations.Digest =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(controllers.digest).flatten
      case ApprovalOperations.Decide =>
        authorizer
          .lend(Grant.ResearchWrite, caller.principal)(controllers.decide(input._1, input._2, input._3, caller))
          .flatten
      case ApprovalOperations.DecideAll =>
        authorizer.lend(Grant.ResearchWrite, caller.principal)(controllers.decideAll(input, caller)).flatten
