package com.histmersion
package domain.research.articles

import util.database.SharedState

final class InMemoryFormattingServiceSuite extends FormattingServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, FormattingService) => A): A =
    val articles = ArticleService.InMemory(SharedState(research))
    use(articles, FormattingService.InMemory(site(articles)))
