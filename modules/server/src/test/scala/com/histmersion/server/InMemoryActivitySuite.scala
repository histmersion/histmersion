package com.histmersion
package server

import domain.automation.agents.{LeaseService, RunService}
import domain.automation.approvals.ApprovalService
import domain.automation.worklists.QueueService
import domain.kernel.entity.Id
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.Ids
import util.jobs.{Job, JobService, RunJobs}

import java.util.Random

final class InMemoryActivitySuite extends ActivityContract:
  protected def withWorld[A](use: ActivityContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    val runJobs = RunJobs.InMemory(memory.cell(Map.empty))
    use(
      ActivityContract.World(
        jobs = JobService.InMemory(memory.cell(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(17))),
        runJobs = runJobs,
        runs = RunService.InMemory(
          runJobs,
          LeaseService.InMemory(memory.cell(Map.empty), clock),
          clock,
          RunServiceContract.ids(clock),
          RunServiceContract.documents
        ),
        queues = QueueService
          .InMemory(memory.cell(Vector.empty), Carried.Site(clock, Ids(clock, Random(19)), TestComposition.origin)),
        approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock),
        clock = clock
      )
    )
