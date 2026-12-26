package com.histmersion
package util.settings

import api.settings.SettingsOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class SettingsHandlers(controllers: SettingsControllers^, authorizer: Authorizer)
    extends Handlers[SettingsOperations]:
  def answer[I, O](operation: SettingsOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case SettingsOperations.Read => authorizer.lend(Grant.SettingsRead, principal)(controllers.page(input)).flatten
      case SettingsOperations.Save =>
        controllers.reach(input) match
          case Setting.Reach.Ordinary =>
            authorizer.lend(Grant.SettingsWrite, principal)(controllers.write(input)).flatten
          case Setting.Reach.Administrative =>
            authorizer
              .lend(Grant.SettingsAdmin, principal)(
                authorizer.lend(Grant.SettingsWrite, principal)(controllers.administer(input)).flatten
              )
              .flatten
      case SettingsOperations.Reload => authorizer.lend(Grant.SettingsWrite, principal)(controllers.reload()).flatten
      case SettingsOperations.RestartServer =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.restart()).flatten
