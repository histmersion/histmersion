package com.histmersion.domain.research.articles

import java.util.concurrent.atomic.AtomicReference

final class InMemoryArticleServiceSuite extends ArticleServiceContract:
  protected def withService[A](fixture: ResearchFixture)(use: ArticleService => A): A =
    use(ArticleService.InMemory(AtomicReference(fixture.state)))
