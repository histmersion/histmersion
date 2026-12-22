package com.histmersion
package server

import domain.automation.agents.{LeaseService, RunService}
import util.database.SharedMemory
import util.jobs.RunJobs

final class InMemoryRunSuite extends RunServiceContract:
  protected def withRuns[A](use: (RunService, LeaseService, LeaseServiceContract.Moving) => A): A =
    val clock = LeaseServiceContract.moving
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val jobs = RunJobs.InMemory(memory.cell(Map.empty))
    use(
      RunService.InMemory(jobs, leases, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
      leases,
      clock
    )
