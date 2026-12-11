package com.histmersion
package domain.research.articles

import java.util.concurrent.atomic.AtomicReference

final class InMemoryFormattingServiceSuite extends FormattingServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, FormattingService) => A): A =
    val articles = ArticleService.InMemory(AtomicReference(research))
    use(articles, FormattingService.InMemory(site(articles)))
