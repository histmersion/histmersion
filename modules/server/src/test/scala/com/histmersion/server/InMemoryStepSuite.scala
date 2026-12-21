package com.histmersion
package server

import domain.automation.agents.{LeaseService, RunService, StepJournal}
import util.database.SharedMemory
import util.jobs.RunJobs

final class InMemoryStepSuite extends StepJournalContract:
  protected def withJournal[A](use: (RunService, LeaseService, StepJournal, LeaseServiceContract.Moving) => A): A =
    val clock = LeaseServiceContract.moving
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val jobs = RunJobs.InMemory(memory.cell(Map.empty))
    val runs = RunService.InMemory(jobs, leases, clock, RunServiceContract.ids(clock))
    use(runs, leases, StepJournal.InMemory(memory.cell(Vector.empty), runs), clock)
