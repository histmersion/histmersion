package com.histmersion
package domain.research.data

import domain.kernel.problem.Problems
import domain.research.articles.{
  Article,
  ArticleService,
  AuditControllers,
  AuditService,
  CoverageService,
  ExportControllers,
  ResearchInventory
}
import util.data.registry.Contribution

final class ResearchData(
    articles: ArticleService,
    audits: AuditService,
    coverage: CoverageService,
    notes: Article.Note.Format,
    wording: AuditControllers.Wording
):
  def inventory: Either[Problems, ResearchInventory] = articles.inventory
  val checks: AuditControllers = AuditControllers(audits, wording)
  val renderer: ExportControllers = ExportControllers(articles, coverage, notes)

object ResearchData:
  def contribution: Contribution = ResearchProtocol.contribution
