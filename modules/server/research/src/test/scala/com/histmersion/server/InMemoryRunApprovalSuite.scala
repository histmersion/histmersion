package com.histmersion
package server

import domain.automation.agents.AgentStateService
import domain.automation.approvals.ApprovalService
import util.database.SharedMemory

final class InMemoryRunApprovalSuite extends RunApprovalContract:
  protected def withWorld[A](use: RunApprovalContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    use(
      RunApprovalContract.World(
        RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
        ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock),
        AgentStateService.InMemory(memory.cell(Map.empty), clock),
        memory,
        clock
      )
    )
