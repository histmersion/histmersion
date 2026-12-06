package com.histmersion.domain.catalogue.periods

import java.util.concurrent.atomic.AtomicReference

final class InMemoryPeriodServiceSuite extends PeriodServiceContract:
  protected def withService[A](use: PeriodService => A): A =
    use(
      PeriodService.InMemory(state =
        AtomicReference(PeriodService.State(periods = Vector.empty, seedVersions = Map.empty))
      )
    )
