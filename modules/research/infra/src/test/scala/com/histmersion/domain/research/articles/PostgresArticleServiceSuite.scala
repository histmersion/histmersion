package com.histmersion
package domain.research.articles

import util.database.SharedTransactor

final class PostgresArticleServiceSuite extends ArticleServiceContract:
  protected def withService[A](fixture: ResearchFixture)(use: ArticleService => A): A =
    ResearchFixture.database("research_r1_service") { database =>
      val _ = database.transactor.write(fixture.insert).getOrElse(fail("fixture insert"))
      use(ArticleService(database.transactor, PostgresArticleRepository()))
    }

  protected def withAtomicService[A](fixture: ResearchFixture)(use: (ArticleService, SharedTransactor) => A): A =
    ResearchFixture.database("research_r17_inventory") { database =>
      val _ = database.transactor.write(fixture.insert).getOrElse(fail("fixture insert"))
      use(ArticleService(database.transactor, PostgresArticleRepository()), database.transactor)
    }
