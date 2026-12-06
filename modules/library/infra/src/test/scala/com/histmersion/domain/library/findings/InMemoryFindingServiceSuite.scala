package com.histmersion.domain.library.findings

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{Samples, SourceService}
import java.util.concurrent.atomic.AtomicReference

final class InMemoryFindingServiceSuite extends FindingServiceContract:
  protected def withService[A](seeded: LibraryState)(use: FindingService => A): A =
    val state = AtomicReference(seeded)
    use(FindingService.InMemory(state, SourceService.InMemory(state, Samples.site)))
