package com.histmersion
package domain.catalogue.places

import util.database.SharedState

final class InMemoryPlaceScopeServiceSuite extends PlaceScopeServiceContract:
  protected def withService[A](seeded: CatalogueState)(use: PlaceScopeService => A): A =
    use(PlaceScopeService.InMemory(SharedState(seeded)))
