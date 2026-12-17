package com.histmersion
package domain.library.acquisition

import api.library.acquisition.AcquisitionOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, RequestedCreator}

final class AcquisitionHandlers(controllers: AcquisitionControllers, authorizer: Authorizer)
    extends Handlers[AcquisitionOperations]:
  def answer[I, O](operation: AcquisitionOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: AcquisitionOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case AcquisitionOperations.List => authorizer.lend(Grant.LibraryRead, principal)(controllers.list(input)).flatten
      case AcquisitionOperations.Add  =>
        RequestedCreator
          .of(caller)
          .flatMap(creator => authorizer.lend(Grant.LibraryWrite, principal)(controllers.add(input, creator)).flatten)
      case AcquisitionOperations.Edit =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.edit(input._1, input._2)).flatten
      case AcquisitionOperations.Remove =>
        authorizer.lend(Grant.LibraryWrite, principal)(controllers.remove(input)).flatten
      case AcquisitionOperations.Export =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.exportText()).flatten
      case AcquisitionOperations.Candidates =>
        authorizer
          .lend(Grant.LibraryRead, principal)(controllers.listed(input._1, input._2, input._3, input._4))
          .flatten
      case AcquisitionOperations.Mark => authorizer.lend(Grant.LibraryWrite, principal)(controllers.mark(input)).flatten
      case AcquisitionOperations.Watches =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.watches(input)).flatten
      case AcquisitionOperations.State =>
        authorizer.lend(Grant.LibraryRead, principal)(controllers.state(input._1, input._2, input._3)).flatten
      case AcquisitionOperations.Why => authorizer.lend(Grant.LibraryRead, principal)(controllers.why(input)).flatten
