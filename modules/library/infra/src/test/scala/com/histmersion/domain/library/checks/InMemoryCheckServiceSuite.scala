package com.histmersion.domain.library.checks

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{Samples, SourceService}
import java.util.concurrent.atomic.AtomicReference

final class InMemoryCheckServiceSuite extends CheckServiceContract:
  protected def withService[A](seeded: LibraryState, budget: Check.Budget)(
      use: (CheckService, SourceService) => A
  ): A =
    val state = AtomicReference(seeded)
    val sources = SourceService.InMemory(state, Samples.site)
    use(CheckService.InMemory(state, site(sources, budget)), sources)
