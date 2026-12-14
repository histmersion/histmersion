package com.histmersion
package domain.library.findings

import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.SharedState

final class InMemoryFindingServiceSuite extends FindingServiceContract:
  protected def withService[A](seeded: LibraryState)(use: FindingService => A): A =
    val state = SharedState(seeded)
    use(FindingService.InMemory(state, SourceService.InMemory(state, Samples.site)))
