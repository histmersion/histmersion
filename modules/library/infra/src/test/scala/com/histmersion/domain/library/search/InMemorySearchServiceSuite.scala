package com.histmersion
package domain.library.search

import domain.library.LibraryState

import java.util.concurrent.atomic.AtomicReference

final class InMemorySearchServiceSuite extends SearchServiceContract:
  protected def withService[A](seeded: LibraryState, placed: Vector[Search.Placed])(use: SearchService => A): A =
    use(SearchService.InMemory(state = AtomicReference(seeded), placed = AtomicReference(placed), site = site))
