package com.histmersion
package domain.media.assets

import api.media.pictures.PictureOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class PictureHandlers(controllers: PictureControllers, authorizer: Authorizer)
    extends Handlers[PictureOperations]:
  def answer[I, O](operation: PictureOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case PictureOperations.List =>
        authorizer.lend(Grant.MediaRead, principal)(controllers.list(input._1, input._2)).flatten
      case PictureOperations.Show   => authorizer.lend(Grant.MediaRead, principal)(controllers.show(input)).flatten
      case PictureOperations.Facets => authorizer.lend(Grant.MediaRead, principal)(controllers.facets).flatten
      case PictureOperations.Geo    =>
        authorizer.lend(Grant.MediaRead, principal)(controllers.geo(input._1, input._2)).flatten
      case PictureOperations.File      => authorizer.lend(Grant.MediaRead, principal)(controllers.file(input)).flatten
      case PictureOperations.Thumbnail =>
        authorizer.lend(Grant.MediaRead, principal)(controllers.thumbnail(input)).flatten
