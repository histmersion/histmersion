package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import util.database.SharedMemory

final class InMemoryCheckedDecisionsSuite extends CheckedDecisionsContract:
  protected def withApprovals[A](use: CheckedDecisionsContract.World => A): A =
    val memory = SharedMemory()
    val approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), CheckedDecisionsContract.clock)
    val clock = LeaseServiceContract.moving
    val storage = RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), RunServiceContract.documents)
    use(CheckedDecisionsContract.World(approvals, memory, storage))
