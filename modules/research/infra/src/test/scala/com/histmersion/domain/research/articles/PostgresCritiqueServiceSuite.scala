package com.histmersion
package domain.research.articles

import domain.library.Citekey

final class PostgresCritiqueServiceSuite extends CritiqueServiceContract:
  protected def withService[A](research: ResearchState, renamed: Map[Citekey, Citekey])(use: CritiqueService => A): A =
    ResearchFixture.database("research_r4_critiques") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      val articles = ArticleService(database.transactor, PostgresArticleRepository())
      use(CritiqueService(CoverageWorld.critiqueSite(articles, renamed)))
    }
