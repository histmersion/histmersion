package com.histmersion
package server.views

import domain.kernel.problem.Problems
import domain.library.citations.{Articles, Edge}
import domain.research.articles.{ArticleService, Slug}

final class ArticleTitles(articles: ArticleService) extends Articles:
  def titles(names: Set[Edge.Name]): Either[Problems, Map[Edge.Name, Articles.Title]] =
    val slugs = names.flatMap(name => Slug.lift.parsed(name).toOption.map(_ -> name)).toMap
    articles
      .refs(slugs.keySet)
      .map(_.flatMap(ref => slugs.get(ref.slug).map(_ -> Articles.Title.lift.carried(ref.title))).toMap)
