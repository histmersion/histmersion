package com.histmersion
package util.data.exchange.handlers

import api.data.exchange.MergeOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}
import util.data.exchange.{BundleImportControllers, HistoryControllers, MergeApplyJobs, MergeControllers}

final class MergeHandlers(
    merges: MergeControllers,
    history: HistoryControllers,
    authorizer: Authorizer,
    imports: BundleImportControllers,
    applies: MergeApplyJobs
) extends Handlers[MergeOperations]:
  def answer[I, O](operation: MergeOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: MergeOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case MergeOperations.Apply =>
        authorizer
          .lend(Grant.SettingsWrite, principal) {
            authorizer
              .lend(Grant.SettingsRead, principal) {
                RequestedCreator.of(caller).flatMap(creator => applies.start(input, creator))
              }
              .flatten
          }
          .flatten
      case MergeOperations.Applied => authorizer.lend(Grant.SettingsRead, principal)(applies.status(input)).flatten
      case MergeOperations.Import  =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            authorizer
              .lend(Grant.SettingsWrite, principal) {
                authorizer.lend(Grant.SettingsRead, principal)(imports.imported(input, creator)).flatten
              }
              .flatten
          )
      case MergeOperations.Read    => authorizer.lend(Grant.SettingsRead, principal)(history.read(input)).flatten
      case MergeOperations.Plan    => authorizer.lend(Grant.SettingsRead, principal)(merges.plan(input)).flatten
      case MergeOperations.Session => authorizer.lend(Grant.SettingsRead, principal)(merges.session(input)).flatten
      case MergeOperations.Save    =>
        authorizer.lend(Grant.SettingsWrite, principal)(merges.put(input._1, input._2)).flatten
      case MergeOperations.Resolutions => authorizer.lend(Grant.SettingsRead, principal)(merges.parse(input)).flatten
      case MergeOperations.List        => authorizer.lend(Grant.SettingsRead, principal)(history.list(input)).flatten
      case MergeOperations.Show        => authorizer.lend(Grant.SettingsRead, principal)(history.show(input)).flatten
      case MergeOperations.Ledger      => authorizer.lend(Grant.SettingsRead, principal)(history.ledger(input)).flatten
