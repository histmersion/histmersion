package com.histmersion
package server.views

import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.ArticleMentions
import domain.research.articles.{Article, ArticleService}

final class ArticleMentioning(articles: ArticleService) extends ArticleMentions:
  def of(citekey: Citekey): Either[Problems, Vector[ArticleMentions.Mention]] =
    articles
      .backlinks(Article.Target.lift.carried(citekey), Article.Link.Kind.Source)
      .map(
        _.map(backlink =>
          ArticleMentions.Mention(
            slug = ArticleMentions.Slug.lift.carried(backlink.slug),
            title = Some(ArticleMentions.Title.lift.carried(backlink.title))
          )
        )
      )
