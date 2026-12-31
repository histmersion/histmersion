package com.histmersion
package server

import domain.automation.models.PlanPoolService
import util.database.SharedMemory

final class InMemoryPlanPoolSuite extends PlanPoolServiceContract:
  protected def withPools[A](use: PlanPoolService => A): A =
    use(PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none)))
