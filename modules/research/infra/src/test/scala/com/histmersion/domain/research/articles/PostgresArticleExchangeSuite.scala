package com.histmersion
package domain.research.articles

final class PostgresArticleExchangeSuite extends ArticleExchangeContract:
  protected def withExchanges[A](use: (ArticleExchange, ArticleExchange) => A): A =
    ResearchFixture.database("research_exchange_lib") { lib =>
      ResearchFixture.database("research_exchange_home") { home =>
        use(
          ArticleExchange(lib.transactor, PostgresArticleExchange()),
          ArticleExchange(home.transactor, PostgresArticleExchange())
        )
      }
    }
