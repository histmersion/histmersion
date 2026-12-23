package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import util.database.SharedMemory

final class InMemoryCheckedDecisionsSuite extends CheckedDecisionsContract:
  protected def withApprovals[A](use: CheckedDecisionsContract.World => A): A =
    val memory = SharedMemory()
    val approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), CheckedDecisionsContract.clock)
    use(CheckedDecisionsContract.World(approvals, memory))
