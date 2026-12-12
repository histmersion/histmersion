package com.histmersion
package domain.research.articles

import java.util.concurrent.atomic.AtomicReference

final class InMemoryAuditServiceSuite extends AuditServiceContract:
  protected def withArticles[A](research: ResearchState)(use: ArticleService => A): A =
    use(ArticleService.InMemory(AtomicReference(research)))

  protected def audits(articles: ArticleService): AuditService = AuditService.InMemory(site(articles))
