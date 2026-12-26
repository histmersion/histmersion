package com.histmersion
package domain.library.search

import util.database.SharedState

final class InMemorySourcePlacesServiceSuite extends SourcePlacesServiceContract:
  protected def withService[A](placed: Vector[Search.Placed])(use: SourcePlacesService => A): A =
    use(SourcePlacesService.InMemory(SharedState(placed)))
