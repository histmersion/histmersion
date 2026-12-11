package com.histmersion
package domain.research.articles

import domain.library.Citekey

import java.util.concurrent.atomic.AtomicReference

final class InMemoryCritiqueServiceSuite extends CritiqueServiceContract:
  protected def withService[A](research: ResearchState, renamed: Map[Citekey, Citekey])(use: CritiqueService => A): A =
    use(
      CritiqueService.InMemory(CoverageWorld.critiqueSite(ArticleService.InMemory(AtomicReference(research)), renamed))
    )
