package com.histmersion
package util.data.maintenance.handlers

import api.data.maintenance.MaintenanceOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}
import util.data.maintenance.MaintenanceControllers

final class MaintenanceHandlers(controllers: MaintenanceControllers^, authorizer: Authorizer)
    extends Handlers[MaintenanceOperations]:
  def answer[I, O](operation: MaintenanceOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: MaintenanceOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case MaintenanceOperations.Restore =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.SettingsWrite, principal)(controllers.restore(input, creator)).flatten
          )
      case MaintenanceOperations.Vacuum =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.SettingsWrite, principal)(controllers.vacuum(input, creator)).flatten
          )
      case MaintenanceOperations.Reindex =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer.lend(Grant.SettingsWrite, principal)(controllers.reindex(input._1, input._2, creator)).flatten
          )
      case MaintenanceOperations.Status => authorizer.lend(Grant.SettingsRead, principal)(controllers.status()).flatten
