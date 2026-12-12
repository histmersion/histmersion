package com.histmersion
package domain.research.articles

final class PostgresAuditServiceSuite extends AuditServiceContract:
  protected def withArticles[A](research: ResearchState)(use: ArticleService => A): A =
    ResearchFixture.database("research_r13_audits") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      use(ArticleService(database.transactor, PostgresArticleRepository()))
    }

  protected def audits(articles: ArticleService): AuditService = AuditService(site(articles))
