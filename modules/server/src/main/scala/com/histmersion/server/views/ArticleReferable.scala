package com.histmersion.server.views

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.research.articles.{ArticleService, Slug}
import com.histmersion.util.identity.{Record, Referable, Reference}

final class ArticleReferable(articles: ArticleService) extends Referable.Owner:
  def kind: Reference.Kind = Reference.Kind.Article

  def known(keys: Set[Reference.Key], uids: Set[Id[Record]]): Either[Problems, Referable.Known] =
    val slugs = keys.flatMap(key => Slug.lift.parsed(key).toOption)
    articles
      .known(slugs, uids)
      .map(found =>
        Referable.Known(
          live = found.articles
            .map(article =>
              Reference.Key.lift.carried(article.slug) -> Referable.Kept(
                uid = Some(article.uid),
                title = Reference.Label.lift.carried(article.title)
              )
            )
            .toMap,
          aliases =
            found.aliases.map((from, into) => Reference.Key.lift.carried(from) -> Reference.Key.lift.carried(into))
        )
      )
