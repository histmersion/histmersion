package com.histmersion.domain.library.citations

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{Samples, SourceService}
import java.util.concurrent.atomic.AtomicReference

final class InMemoryCitationServiceSuite extends CitationServiceContract:
  protected def withService[A](seeded: LibraryState)(use: CitationService => A): A =
    val state = AtomicReference(seeded)
    use(CitationService.InMemory(state, site(SourceService.InMemory(state, Samples.site))))
