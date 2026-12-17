package com.histmersion
package domain.catalogue.places

import api.catalogue.places.Place as WirePlace
import api.catalogue.places.PlacesOperations
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.{Caller, Handlers, Presentation, RequestedCreator}

final class PlacesHandlers(
    controllers: PlacesControllers^,
    authorizer: Authorizer,
    presentation: Presentation[WirePlace.Detail] = Presentation.unchanged
) extends Handlers[PlacesOperations]:
  def answer[I, O](operation: PlacesOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    answerFrom(operation, input, Caller.direct(principal))

  override def answerFrom[I, O](operation: PlacesOperations[I, O], input: I, caller: Caller): Either[Problems, O] =
    val principal = caller.principal
    operation match
      case PlacesOperations.Search =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(controllers.search(input._1, input._2, input._3))
          .flatten
      case PlacesOperations.Geo =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(
            controllers.geo(input._1, asOf = input._2, input._3, from = input._4, to = input._5, input._6)
          )
          .flatten
      case PlacesOperations.Names =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.names(input)).flatten
      case PlacesOperations.Overrides =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.overrides(input)).flatten
      case PlacesOperations.Show =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(presentation.read(controllers.show(input._1, input._2, input._3)))
          .flatten
      case PlacesOperations.Children =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.children(input._1, input._2)).flatten
      case PlacesOperations.Tree =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.tree(input._1, input._2, input._3)).flatten
      case PlacesOperations.Footprints =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.footprints(input._1, input._2)).flatten
      case PlacesOperations.Links =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.links(input)).flatten
      case PlacesOperations.AddPlace =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.addPlace(input)).flatten
          )
      case PlacesOperations.NameAdd =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.nameAdd(input._1, input._2)).flatten
      case PlacesOperations.NameRemove =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.nameRemove(input._1, input._2)).flatten
      case PlacesOperations.Override =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.setOverride(input._1, input._2)).flatten
          )
      case PlacesOperations.Merge =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.merge(input._1, input._2)).flatten
      case PlacesOperations.Remove =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.remove(input._1, input._2)).flatten
      case PlacesOperations.Rename =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.rename(input._1, input._2)).flatten
      case PlacesOperations.SiteTypesRefine =>
        RequestedCreator
          .of(caller)
          .flatMap(creator =>
            given Creator = creator
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.refineSiteTypes(input)).flatten
          )
