package com.histmersion
package server

import domain.automation.managers.{ManagerService, ManagerState}
import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import util.database.SharedMemory
import util.jobs.RunJobs

import java.util.concurrent.atomic.AtomicLong

final class InMemorySteeringSuite extends SteeringContract:
  protected def withWorld[A](use: SteeringContract.World => A): A =
    val memory = SharedMemory()
    val runs = AtomicLong(0)
    use(
      SteeringContract.World(
        ManagerService.InMemory(
          memory.cell(ManagerState.empty),
          KnownGoals.of(memory, Vector(Goal.Slug("rome"))),
          TestComposition.clock
        ),
        memory,
        () => Id.v7[RunJobs.Row](TestComposition.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
      )
    )
