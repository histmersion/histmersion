package com.histmersion
package server

import domain.automation.models.PlanPoolService
import util.database.{SharedMemory, SharedTransactor}

final class InMemoryQuotaPublicationSuite extends QuotaPublicationContract:
  protected def withStorage[A](
      use: (RunStorage, PlanPoolService, SharedTransactor, LeaseServiceContract.Moving) => A
  ): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    use(
      RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), documents = RunServiceContract.documents),
      PlanPoolService.InMemory(memory.cell(PlanPoolService.Pools.none)),
      memory,
      clock
    )
