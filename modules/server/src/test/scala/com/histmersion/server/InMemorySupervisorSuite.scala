package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, RunService}
import domain.automation.managers.{ManagerService, ManagerState, ScheduleService}
import domain.kernel.entity.IdSource
import util.database.SharedMemory
import util.jobs.RunJobs

final class InMemorySupervisorSuite extends SupervisorContract:
  protected def withEngine[A](use: SupervisorContract.Engine => A): A =
    val clock = TestComposition.clock
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = leases
      .takeOver(Lease.Name.agents, Lease.Owner("supervisor:1"), Lease.Ttl(300L))
      .getOrElse(fail("the lease"))
    val runs = RunService.InMemory(
      RunJobs.InMemory(memory.cell(Map.empty)),
      leases,
      clock,
      IdSource.counting(clock.instant()),
      RunServiceContract.documents
    )
    val managers = ManagerService.InMemory(memory.cell(ManagerState.empty), clock)
    use(
      SupervisorContract.Engine(
        managers,
        runs,
        leases,
        lease,
        ScheduleService.InMemory(memory.cell(Vector.empty), memory, managers, clock)
      )
    )
