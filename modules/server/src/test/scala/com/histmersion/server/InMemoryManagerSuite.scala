package com.histmersion
package server

import domain.automation.managers.{ManagerService, ManagerState}
import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import util.database.SharedMemory
import util.jobs.RunJobs

import java.time.Clock
import java.util.concurrent.atomic.AtomicLong

final class InMemoryManagerSuite extends ManagerServiceContract:
  protected def withService[A](use: (ManagerService, () => Id[RunJobs.Row]) => A): A =
    val runs = AtomicLong(0)
    val memory = SharedMemory()
    use(
      ManagerService.InMemory(memory.cell(ManagerState.empty), KnownGoals.none(memory), TestComposition.clock),
      () => Id.v7[RunJobs.Row](TestComposition.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
    )

  protected def withGoals[A](goals: Vector[Goal.Slug], clock: Clock)(
      use: (ManagerService, () => Id[RunJobs.Row]) => A
  ): A =
    val runs = AtomicLong(0)
    val memory = SharedMemory()
    use(
      ManagerService.InMemory(memory.cell(ManagerState.empty), KnownGoals.of(memory, goals), clock),
      () => Id.v7[RunJobs.Row](TestComposition.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
    )
