package com.histmersion
package domain.research.articles

final class PostgresDraftServiceSuite extends DraftServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, DraftService) => A): A =
    ResearchFixture.database("research_r11_drafts") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      val articles = ArticleService(database.transactor, PostgresArticleRepository())
      use(articles, DraftService(site(articles)))
    }
