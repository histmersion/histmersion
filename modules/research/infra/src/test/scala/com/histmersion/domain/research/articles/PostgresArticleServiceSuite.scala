package com.histmersion.domain.research.articles

final class PostgresArticleServiceSuite extends ArticleServiceContract:
  protected def withService[A](fixture: ResearchFixture)(use: ArticleService => A): A =
    ResearchFixture.database("research_r1_service") { database =>
      val _ = database.transactor.write(fixture.insert).getOrElse(fail("fixture insert"))
      use(ArticleService(database.transactor, PostgresArticleRepository()))
    }
