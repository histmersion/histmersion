package com.histmersion
package server

import domain.automation.managers.{ManagerService, ManagerState}
import domain.kernel.entity.Id
import util.database.SharedMemory
import util.jobs.RunJobs

import java.util.concurrent.atomic.AtomicLong

final class InMemoryManagerSuite extends ManagerServiceContract:
  protected def withService[A](use: (ManagerService, () => Id[RunJobs.Row]) => A): A =
    val runs = AtomicLong(0)
    use(
      ManagerService.InMemory(SharedMemory().cell(ManagerState.empty), TestComposition.clock),
      () => Id.v7[RunJobs.Row](TestComposition.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
    )
