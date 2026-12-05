package com.histmersion.domain.library.sources

import com.histmersion.domain.library.LibraryState
import java.util.concurrent.atomic.AtomicReference

final class InMemorySourceServiceSuite extends SourceServiceContract:
  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A =
    use(SourceService.InMemory(AtomicReference(seeded), Samples.site))
