package com.histmersion.domain.research.articles

import com.histmersion.api.research.articles.{ArticleOperations, Slug as WireSlug}
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.operations.registry.Handlers

final class ArticlesHandlers(articles: ArticleService, authorizer: Authorizer) extends Handlers[ArticleOperations]:
  private def slugs: Either[Problems, Vector[WireSlug]] =
    articles.slugs.map(_.map(WireSlug.lift.carried(_)))

  def answer[I, O](operation: ArticleOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case ArticleOperations.Slugs => authorizer.lend(Grant.ResearchRead, principal)(slugs).flatten
