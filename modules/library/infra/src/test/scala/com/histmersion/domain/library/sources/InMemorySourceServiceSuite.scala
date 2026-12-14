package com.histmersion
package domain.library.sources

import domain.library.LibraryState
import util.database.SharedState

final class InMemorySourceServiceSuite extends SourceServiceContract:
  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A =
    use(SourceService.InMemory(SharedState(seeded), Samples.site))
