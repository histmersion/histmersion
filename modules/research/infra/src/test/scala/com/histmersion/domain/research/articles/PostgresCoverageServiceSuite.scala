package com.histmersion
package domain.research.articles

import domain.library.search.Search

final class PostgresCoverageServiceSuite extends CoverageServiceContract:
  protected def withService[A](research: ResearchState, most: Search.Selection.Most)(
      use: CoverageService => A
  ): A =
    ResearchFixture.database("research_r3_coverage") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      use(CoverageService(site(ArticleService(database.transactor, PostgresArticleRepository()), most)))
    }
