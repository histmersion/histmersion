package com.histmersion.util.settings

import com.histmersion.api.settings.SettingsOperations
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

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
