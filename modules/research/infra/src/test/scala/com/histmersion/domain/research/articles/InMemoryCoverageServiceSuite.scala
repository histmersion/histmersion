package com.histmersion
package domain.research.articles

import domain.library.search.Search
import util.database.SharedState

final class InMemoryCoverageServiceSuite extends CoverageServiceContract:
  protected def withService[A](research: ResearchState, most: Search.Selection.Most)(
      use: CoverageService => A
  ): A =
    use(CoverageService.InMemory(site(ArticleService.InMemory(SharedState(research)), most)))
