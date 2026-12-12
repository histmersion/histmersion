package com.histmersion
package server

import api.catalogue.events.{CatalogueProvider, EventCataloguesOperations}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers
import util.plugins.PluginSet
import util.plugins.guard.Guarded
import util.runtime.Live

final class CatalogueProviderHandlers(plugins: Live[PluginSet], guarded: Guarded, authorizer: Authorizer)
    extends Handlers[EventCataloguesOperations]:
  def answer[I, O](operation: EventCataloguesOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case EventCataloguesOperations.List =>
        authorizer
          .lend(Grant.CatalogueRead, principal) {
            val answers = plugins.current.catalogues.map { contribution =>
              guarded.catalogue(contribution).describe.map { info =>
                CatalogueProvider(
                  CatalogueProvider.Id.lift.carried(contribution.id),
                  CatalogueProvider.Title.lift.carried(info.title),
                  CatalogueProvider.Licence.lift.carried(info.licence),
                  CatalogueProvider.Citation.lift.carried(info.citation),
                  CatalogueProvider.Home.lift.carried(info.home)
                )
              }
            }
            answers
              .collectFirst { case Left(problems) => problems }
              .toLeft(answers.collect { case Right(info) => info })
          }
          .flatten
