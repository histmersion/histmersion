package com.histmersion
package server

import domain.automation.agents.{LeaseService, RunService}
import util.database.SharedMemory
import util.jobs.RunJobs

import java.time.Clock

final class InMemoryRunPredecessorSuite extends RunPredecessorContract:
  protected def withPrevious[A](use: (RunJobs, RunService, Clock) => A): A =
    val clock = LeaseServiceContract.moving
    val memory = SharedMemory()
    val jobs = RunJobs.InMemory(memory.cell(Map.empty))
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    use(
      jobs,
      RunService.InMemory(jobs, leases, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
      clock
    )
