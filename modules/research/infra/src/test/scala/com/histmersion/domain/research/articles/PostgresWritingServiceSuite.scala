package com.histmersion
package domain.research.articles

final class PostgresWritingServiceSuite extends WritingServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, WritingService.Site) => A): A =
    ResearchFixture.database("research_r6_writing") { database =>
      val inserted = database.transactor.write(
        ResearchFixture.catalogued(CoverageWorld.sources).flatMap(_ => ResearchFixture(research).insert)
      )
      val _ = inserted.getOrElse(fail("fixture insert"))
      val articles = ArticleService(database.transactor, PostgresArticleRepository())
      use(articles, site(articles))
    }

  protected def writing(site: WritingService.Site): WritingService = WritingService(site)
