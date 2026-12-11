package com.histmersion
package domain.research.articles

import domain.library.search.Search

import java.util.concurrent.atomic.AtomicReference

final class InMemoryCoverageServiceSuite extends CoverageServiceContract:
  protected def withService[A](research: ResearchState, most: Search.Selection.Most)(
      use: CoverageService => A
  ): A =
    use(CoverageService.InMemory(site(ArticleService.InMemory(AtomicReference(research)), most)))
