package com.histmersion
package server

import domain.automation.managers.{ManagerService, ManagerState, Schedules, ScheduleService}
import domain.automation.subjects.Goal
import util.database.SharedMemory

final class InMemoryScheduleServiceSuite extends ScheduleServiceContract:
  protected def withSchedules[A](legacy: Vector[Schedules.Legacy])(use: ScheduleServiceContract.World => A): A =
    val clock = TestComposition.clock
    val memory = SharedMemory()
    val managers = ManagerService.InMemory(
      memory.cell(ManagerState.empty),
      KnownGoals.of(memory, Vector(Goal.Slug("hittites"), Goal.Slug("luwians"))),
      clock
    )
    val schedules = ScheduleService.InMemory(memory.cell(Vector.empty), memory, managers, clock)
    schedules.seeded(legacy)
    use(ScheduleServiceContract.World(managers, schedules))
