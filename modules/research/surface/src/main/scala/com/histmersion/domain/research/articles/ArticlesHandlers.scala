package com.histmersion
package domain.research.articles

import api.research.articles.ArticleOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class ArticlesHandlers(controllers: ArticlesControllers, coverage: CoverageControllers, authorizer: Authorizer)
    extends Handlers[ArticleOperations]:
  def answer[I, O](operation: ArticleOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case ArticleOperations.Slugs          => authorizer.lend(Grant.ResearchRead, principal)(controllers.slugs).flatten
      case ArticleOperations.SourceArticles =>
        authorizer.lend(Grant.ResearchRead, principal)(controllers.sourceArticles(input)).flatten
      case ArticleOperations.CoverageOf =>
        authorizer.lend(Grant.ResearchRead, principal)(coverage.coverage(input)).flatten
