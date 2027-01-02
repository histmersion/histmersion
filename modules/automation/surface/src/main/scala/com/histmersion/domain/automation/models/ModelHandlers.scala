package com.histmersion
package domain.automation.models

import api.automation.models.ModelOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class ModelHandlers(
    controllers: ModelControllers,
    providers: ProviderControllers,
    switches: ProviderSwitchControllers,
    authorizer: Authorizer
) extends Handlers[ModelOperations]:
  def answer[I, O](operation: ModelOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: ModelOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case ModelOperations.Models =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.models).flatten
      case ModelOperations.SetChain =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.setChain(input._1, input._2)).flatten
      case ModelOperations.ResetChain =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.resetChain(input)).flatten
      case ModelOperations.SetAllowance =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.setAllowance(input)).flatten
      case ModelOperations.RemoveAllowance =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.removeAllowance(input)).flatten
      case ModelOperations.Quota =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.quota).flatten
      case ModelOperations.SetPool =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.setPool(input._1, input._2)).flatten
      case ModelOperations.SetFallthrough =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.setFallthrough(input._1, input._2)).flatten
      case ModelOperations.Refresh =>
        authorizer.lend(Grant.SettingsWrite, principal)(controllers.refreshed(input)).flatten
      case ModelOperations.Doctor =>
        authorizer.lend(Grant.SettingsRead, principal)(providers.doctor(input)).flatten
      case ModelOperations.Probe =>
        authorizer.lend(Grant.SettingsWrite, principal)(providers.probe(input)).flatten
      case ModelOperations.Providers =>
        authorizer.lend(Grant.SettingsRead, principal)(switches.standing).flatten
      case ModelOperations.SwitchProvider =>
        authorizer
          .lend(Grant.SettingsAdmin, principal)(
            authorizer.lend(Grant.SettingsWrite, principal)(switches.switched(input._1, input._2)).flatten
          )
          .flatten
