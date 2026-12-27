package com.histmersion
package server

import domain.automation.managers.{ManagerService, ManagerState}
import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import util.database.SharedMemory
import util.jobs.RunJobs

import java.util.concurrent.atomic.AtomicLong

final class InMemoryManagerSuite extends ManagerServiceContract:
  protected def withService[A](use: (ManagerService, () => Id[RunJobs.Row]) => A): A =
    val runs = AtomicLong(0)
    val memory = SharedMemory()
    use(
      ManagerService.InMemory(memory.cell(ManagerState.empty), KnownGoals.none(memory), TestComposition.clock),
      () => Id.v7[RunJobs.Row](TestComposition.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
    )

  protected def withGoal[A](goal: Goal.Slug)(use: ManagerService => A): A =
    val memory = SharedMemory()
    use(
      ManagerService.InMemory(
        memory.cell(ManagerState.empty),
        KnownGoals.of(memory, Vector(goal)),
        TestComposition.clock
      )
    )
