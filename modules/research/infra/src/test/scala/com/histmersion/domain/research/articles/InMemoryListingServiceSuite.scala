package com.histmersion
package domain.research.articles

import util.database.SharedState

final class InMemoryListingServiceSuite extends ListingServiceContract:
  protected def withService[A](research: ResearchState)(use: ListingService => A): A =
    use(ListingService.InMemory(site(ArticleService.InMemory(SharedState(research)))))
