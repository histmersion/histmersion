package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, RunService}
import domain.automation.managers.{ManagerService, ManagerState, ScheduleService}
import domain.automation.scheduler.SchedulerService
import domain.automation.subjects.Goal
import domain.automation.worklists.QueueService
import domain.kernel.entity.IdSource
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.Ids
import util.jobs.RunJobs

import java.util.Random

final class InMemorySupervisorSuite extends LibraryKindsContract:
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
    val managers = ManagerService.InMemory(
      memory.cell(ManagerState.empty),
      KnownGoals.of(memory, Vector(Goal.Slug("zq-goal"), Goal.Slug("zq-gone"))),
      clock
    )
    use(
      SupervisorContract.Engine(
        managers,
        runs,
        leases,
        lease,
        ScheduleService.InMemory(memory.cell(Vector.empty), memory, managers, clock),
        QueueService.InMemory(
          memory.cell(Vector.empty),
          Carried.Site(clock, Ids(clock, Random(61)), TestComposition.origin)
        ),
        SchedulerService.InMemory.store(memory.cell(Option.empty[SchedulerService.Chosen]), clock)
      )
    )
