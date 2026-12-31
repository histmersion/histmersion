package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.managers.{ManagerService, ManagerState}
import util.database.SharedMemory

final class InMemoryHintBookSuite extends HintBookContract:
  protected def withBook[A](use: HintBookContract.World => A): A =
    val clock = TestComposition.clock
    val memory = SharedMemory()
    val managers = ManagerService.InMemory(memory.cell(ManagerState.empty), KnownGoals.none(memory), clock)
    val approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock)
    use(HintBookContract.World(managers, approvals, HintBookContract.book(managers, approvals, memory), memory))
