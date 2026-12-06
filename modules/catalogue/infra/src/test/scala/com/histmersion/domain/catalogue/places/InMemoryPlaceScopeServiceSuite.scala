package com.histmersion.domain.catalogue.places

import com.histmersion.domain.catalogue.CatalogueState
import java.util.concurrent.atomic.AtomicReference

final class InMemoryPlaceScopeServiceSuite extends PlaceScopeServiceContract:
  protected def withService[A](seeded: CatalogueState)(use: PlaceScopeService => A): A =
    use(PlaceScopeService.InMemory(AtomicReference(seeded)))
