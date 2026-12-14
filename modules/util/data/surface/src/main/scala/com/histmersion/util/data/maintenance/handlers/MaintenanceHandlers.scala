package com.histmersion
package util.data.maintenance.handlers

import api.data.maintenance.MaintenanceOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.data.maintenance.MaintenanceControllers

final class MaintenanceHandlers(controllers: MaintenanceControllers^, authorizer: Authorizer)
    extends Handlers[MaintenanceOperations]:
  def answer[I, O](operation: MaintenanceOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case MaintenanceOperations.Restore =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.restore(input)).flatten
      case MaintenanceOperations.Vacuum =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.vacuum(input)).flatten
      case MaintenanceOperations.Reindex =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.reindex(input._1, input._2)).flatten
      case MaintenanceOperations.Status => authorizer.lend(Grant.SettingsRead, principal)(controllers.status()).flatten
