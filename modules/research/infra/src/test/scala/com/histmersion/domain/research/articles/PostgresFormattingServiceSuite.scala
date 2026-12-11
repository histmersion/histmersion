package com.histmersion
package domain.research.articles

final class PostgresFormattingServiceSuite extends FormattingServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, FormattingService) => A): A =
    ResearchFixture.database("research_r12_formatting") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      val articles = ArticleService(database.transactor, PostgresArticleRepository())
      use(articles, FormattingService(site(articles)))
    }
