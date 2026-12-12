package com.histmersion
package domain.research.articles

import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.kernel.problem.Problems

final class GetControllers(articles: ArticlesControllers, puts: PutControllers):
  def get(asked: WireSlug, brief: WireArticle.Brief): Either[Problems, WireArticle.Shown] =
    articles
      .view(Slug.Asked.lift.carried(asked))
      .flatMap(view =>
        if brief == WireArticle.Brief(literal = true) then Right(PutControllers.wire(view, Vector.empty, None))
        else puts.shown(view)
      )
