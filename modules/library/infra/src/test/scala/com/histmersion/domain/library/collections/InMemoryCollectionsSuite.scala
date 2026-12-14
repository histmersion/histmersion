package com.histmersion
package domain.library.collections

import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.SharedState

final class InMemoryCollectionsSuite extends CollectionsContract:
  protected def withSources[A](use: SourceService => A): A =
    use(SourceService.InMemory(SharedState(LibraryState.empty), Samples.site))
