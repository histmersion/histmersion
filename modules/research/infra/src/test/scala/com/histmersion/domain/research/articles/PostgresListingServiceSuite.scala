package com.histmersion
package domain.research.articles

final class PostgresListingServiceSuite extends ListingServiceContract:
  protected def withService[A](research: ResearchState)(use: ListingService => A): A =
    ResearchFixture.database("research_r2_listing") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      use(ListingService(site(ArticleService(database.transactor, PostgresArticleRepository()))))
    }
