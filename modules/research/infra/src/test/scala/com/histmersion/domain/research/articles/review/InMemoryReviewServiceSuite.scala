package com.histmersion
package domain.research.articles.review

import domain.research.articles.{ArticleService, ResearchState}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryReviewServiceSuite extends ReviewServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, LedgerService) => A): A =
    val state = AtomicReference(research)
    use(ArticleService.InMemory(state), LedgerService.InMemory(state))
