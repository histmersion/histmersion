package com.histmersion
package domain.media.assets

import api.media.assets.AssetOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class FigureHandlers(controllers: FigureControllers, uploads: FigureUploads, authorizer: Authorizer)
    extends Handlers[AssetOperations]:
  def answer[I, O](operation: AssetOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case AssetOperations.Figures =>
        authorizer.lend(Grant.MediaRead, principal)(controllers.figures(input)).flatten
      case AssetOperations.Detail =>
        authorizer.lend(Grant.MediaRead, principal)(controllers.detail(input._1, input._2)).flatten
      case AssetOperations.File =>
        authorizer.lend(Grant.MediaRead, principal)(controllers.file(input._1, input._2)).flatten
      case AssetOperations.Upload =>
        authorizer.lend(Grant.MediaWrite, principal)(uploads.store(input._1, input._2)).flatten
      case AssetOperations.Patch =>
        authorizer.lend(Grant.MediaWrite, principal)(controllers.patch(input._1, input._2, input._3)).flatten
