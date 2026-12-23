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
    val principal = caller.principal
    operation match
      case QueueOperations.ExportQueue =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.exported(input)).flatten
      case QueueOperations.ImportQueue =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.ResearchWrite, principal)(controllers.imported(input._1, input._2, creator))
              .flatten
          )
      case QueueOperations.ListQueue =>
        authorizer
          .lend(Grant.ResearchRead, principal)(
            controllers
              .list(input._1, all = input._2, goal = input._3, job = input._4, limit = input._5, before = input._6)
          )
          .flatten
      case QueueOperations.AddItem =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.add(input._1, input._2, caller)).flatten
      case QueueOperations.PatchItem =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.patch(input._1, input._2, caller)).flatten
      case QueueOperations.DeleteItem =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.delete(input, caller)).flatten
