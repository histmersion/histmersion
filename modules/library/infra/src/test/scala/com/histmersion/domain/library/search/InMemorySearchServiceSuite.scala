package com.histmersion
package domain.library.search

import domain.library.LibraryState
import util.database.SharedState

final class InMemorySearchServiceSuite extends SearchServiceContract:
  protected def withService[A](seeded: LibraryState, placed: Vector[Search.Placed])(use: SearchService => A): A =
    use(SearchService.InMemory(state = SharedState(seeded), placed = SharedState(placed), site = site))
