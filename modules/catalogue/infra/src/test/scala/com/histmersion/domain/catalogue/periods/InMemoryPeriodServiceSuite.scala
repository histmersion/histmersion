package com.histmersion
package domain.catalogue.periods

import util.database.SharedState

final class InMemoryPeriodServiceSuite extends PeriodServiceContract:
  protected def withService[A](use: PeriodService => A): A =
    use(
      PeriodService.InMemory(state = SharedState(PeriodService.State(periods = Vector.empty, seedVersions = Map.empty)))
    )
