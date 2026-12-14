package com.histmersion
package domain.media.imports

import api.kernel.operation.Surface
import api.media.imports.ImportOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers}

final class ImportHandlers(controllers: ImportsControllers^, authorizer: Authorizer) extends Handlers[ImportOperations]:
  def answer[I, O](operation: ImportOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller(principal, Surface.Rest))

  override def answerFrom[I, O](operation: ImportOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val surface = caller.surface match
      case Surface.Rest => Creator.Surface.Rest
      case Surface.Mcp  => Creator.Surface.Mcp
      case Surface.Cli  => Creator.Surface.Cli
    val creator = Creator.Unattributed(surface)
    operation match
      case ImportOperations.Providers => authorizer.lend(Grant.MediaRead, caller.principal)(controllers.list).flatten
      case ImportOperations.Run       =>
        authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.run(input, creator)).flatten
      case ImportOperations.Start =>
        authorizer.lend(Grant.MediaWrite, caller.principal)(controllers.start(input, creator)).flatten
