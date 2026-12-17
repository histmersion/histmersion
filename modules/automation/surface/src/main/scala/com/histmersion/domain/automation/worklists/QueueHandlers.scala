package com.histmersion
package domain.automation.worklists

import api.automation.worklists.QueueOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class QueueHandlers(controllers: QueueControllers, authorizer: Authorizer) extends Handlers[QueueOperations]:
  def answer[I, O](operation: QueueOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: QueueOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    operation match
      case QueueOperations.ExportQueue =>
        authorizer.lend(Grant.ResearchRead, caller.principal)(controllers.exported(input)).flatten
      case QueueOperations.ImportQueue =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.ResearchWrite, caller.principal)(controllers.imported(input._1, input._2, creator))
              .flatten
          )
