package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.managers.{ManagerService, ManagerState}
import domain.automation.worklists.QueueService
import domain.kernel.entity.Id
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{Ids, Origin}

import java.util.{Random, UUID}

final class InMemoryAutopilotWorkSuite extends AutopilotWorkContract:
  protected def withWork[A](use: AutopilotWorkContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    val site = Carried.Site(
      AutopilotWorkContract.clock,
      Ids(AutopilotWorkContract.clock, Random(41)),
      Id.of[Origin](UUID(1L, 9L))
    )
    use(
      AutopilotWorkContract.World(
        ApprovalService.InMemory(memory, memory.cell(Vector.empty), AutopilotWorkContract.clock),
        memory,
        RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
        ManagerService.InMemory(
          memory.cell(ManagerState.empty),
          KnownGoals.none(memory),
          AutopilotWorkContract.clock
        ),
        QueueService.InMemory(memory.cell(Vector.empty), site)
      )
    )
