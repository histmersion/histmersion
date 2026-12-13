package com.histmersion
package server

import domain.automation.subjects.Subject
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.Sweeping
import domain.research.articles.{ArticleService, Slug}

final class ArticleCandidates(articles: ArticleService) extends Sweeping.Articles:
  def cited(article: Subject): Either[Problems, Vector[Citekey]] = Slug.lift.parsed(article).toOption match
    case None       => Right(Vector.empty)
    case Some(slug) => articles.cites(slug).map(_.flatMap(_.citekey))
