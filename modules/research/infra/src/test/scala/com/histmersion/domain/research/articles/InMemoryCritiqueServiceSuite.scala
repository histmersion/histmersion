package com.histmersion
package domain.research.articles

import domain.library.Citekey
import util.database.SharedState

final class InMemoryCritiqueServiceSuite extends CritiqueServiceContract:
  protected def withService[A](research: ResearchState, renamed: Map[Citekey, Citekey])(use: CritiqueService => A): A =
    use(
      CritiqueService.InMemory(CoverageWorld.critiqueSite(ArticleService.InMemory(SharedState(research)), renamed))
    )
