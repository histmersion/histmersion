package com.histmersion
package util.data.mirror.handlers

import api.data.mirror.MirrorOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.data.mirror.MirrorControllers

final class MirrorHandlers(controllers: MirrorControllers, authorizer: Authorizer) extends Handlers[MirrorOperations]:
  def answer[I, O](operation: MirrorOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case MirrorOperations.Index =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.index(input)).flatten
      case MirrorOperations.Note =>
        authorizer.lend(Grant.SettingsRead, principal)(controllers.note(input._1, input._2)).flatten
