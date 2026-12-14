package com.histmersion
package domain.research.articles

import util.database.SharedState

final class InMemoryArticleServiceSuite extends ArticleServiceContract:
  protected def withService[A](fixture: ResearchFixture)(use: ArticleService => A): A =
    use(ArticleService.InMemory(SharedState(fixture.state)))
