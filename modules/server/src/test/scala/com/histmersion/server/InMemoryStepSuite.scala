package com.histmersion
package server

import domain.automation.agents.{LeaseService, RunService, StepJournal}
import util.database.SharedMemory

final class InMemoryStepSuite extends RunStorageJsonContract:
  protected def withJournal[A](use: (RunService, LeaseService, StepJournal, LeaseServiceContract.Moving) => A): A =
    val clock = LeaseServiceContract.moving
    val storage = RunStorage.inMemory(
      SharedMemory(),
      clock,
      RunServiceContract.ids(clock),
      documents = RunServiceContract.documents
    )
    use(storage.runs, storage.leases, storage.journal, clock)
