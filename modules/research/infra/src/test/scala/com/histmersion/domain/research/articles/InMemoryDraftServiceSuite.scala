package com.histmersion
package domain.research.articles

import util.database.SharedState

final class InMemoryDraftServiceSuite extends DraftServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, DraftService) => A): A =
    val state = SharedState(research)
    val articles = ArticleService.InMemory(state)
    val result = use(articles, DraftService.InMemory(site(articles)))
    assertEquals(state.get(), research)
    result
