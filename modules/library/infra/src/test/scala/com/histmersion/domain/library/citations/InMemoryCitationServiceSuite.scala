package com.histmersion
package domain.library.citations

import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.SharedState

final class InMemoryCitationServiceSuite extends CitationServiceContract:
  protected def withService[A](seeded: LibraryState)(use: CitationService => A): A =
    val state = SharedState(seeded)
    use(CitationService.InMemory(state, site(SourceService.InMemory(state, Samples.site))))
