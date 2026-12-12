package com.histmersion
package domain.library.collections

import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryCollectionsSuite extends CollectionsContract:
  protected def withSources[A](use: SourceService => A): A =
    use(SourceService.InMemory(AtomicReference(LibraryState.empty), Samples.site))
