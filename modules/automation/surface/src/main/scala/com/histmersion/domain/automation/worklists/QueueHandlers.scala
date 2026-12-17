package com.histmersion
package domain.automation.worklists

import api.automation.worklists.QueueOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class QueueHandlers(controllers: QueueControllers, authorizer: Authorizer) extends Handlers[QueueOperations]:
  def answer[I, O](operation: QueueOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case QueueOperations.ExportQueue =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.exported(input)).flatten
      case QueueOperations.ImportQueue =>
        authorizer.lend(Grant.ResearchWrite, principal)(controllers.imported(input._1, input._2)).flatten
