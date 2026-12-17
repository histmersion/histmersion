package com.histmersion
package domain.research.data

import domain.kernel.problem.Problems
import domain.research.articles.ArticleService
import util.data.diagnostics.{Figure, Figures}
import util.data.registry.Contribution

final class ResearchFigures(articles: ArticleService) extends Figures:
  def owner: Contribution.Owner = ResearchProtocol.contribution.owner

  def counted(): Either[Problems, Vector[Figure]] = articles.inventory.map(_.figures)
