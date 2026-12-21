package com.histmersion
package server

import domain.automation.agents.AgentStateService
import domain.automation.approvals.ApprovalService
import util.database.SharedMemory

final class InMemoryApprovalSuite extends ApprovalServiceContract:
  protected def withWorld[A](use: ApprovalServiceContract.World => A): A =
    val memory = SharedMemory()
    use(
      ApprovalServiceContract.World(
        ApprovalService.InMemory(memory, memory.cell(Vector.empty), ApprovalServiceContract.clock),
        AgentStateService.InMemory(memory.cell(Map.empty), ApprovalServiceContract.clock),
        memory
      )
    )
