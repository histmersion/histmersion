package com.histmersion
package util.data.storage.handlers

import api.data.storage.StorageOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.data.storage.StorageControllers

final class StorageHandlers(controllers: StorageControllers^, authorizer: Authorizer)
    extends Handlers[StorageOperations]:
  def answer[I, O](operation: StorageOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case StorageOperations.Read => authorizer.lend(Grant.SettingsRead, principal)(controllers.read())
