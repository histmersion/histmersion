package com.histmersion
package domain.research.articles

import util.database.SharedState

final class InMemoryAuditServiceSuite extends AuditServiceContract:
  protected def withArticles[A](research: ResearchState)(use: ArticleService => A): A =
    use(ArticleService.InMemory(SharedState(research)))

  protected def audits(articles: ArticleService): AuditService = AuditService.InMemory(site(articles))
