package com.histmersion
package domain.library.checks

import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.SharedState

final class InMemoryCheckServiceSuite extends CheckServiceContract:
  protected def withService[A](seeded: LibraryState, budget: Check.Budget)(
      use: (CheckService, SourceService) => A
  ): A =
    val state = SharedState(seeded)
    val sources = SourceService.InMemory(state, Samples.site)
    use(CheckService.InMemory(state, site(sources, budget)), sources)
