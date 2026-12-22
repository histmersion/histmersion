package com.histmersion
package domain.research.articles

import util.database.SharedState

final class InMemoryArticleExchangeSuite extends ArticleExchangeContract:
  protected def withExchanges[A](use: (ArticleExchange, ArticleExchange) => A): A =
    use(
      ArticleExchange.InMemory(SharedState(ResearchState.empty)),
      ArticleExchange.InMemory(SharedState(ResearchState.empty))
    )
