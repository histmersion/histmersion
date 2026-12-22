package com.histmersion
package server

import domain.automation.agents.{
  LeaseService,
  PostgresLeaseRepository,
  PostgresStepRepository,
  RunService,
  StepJournal,
  StoredStepFailures
}
import domain.kernel.database.Transactor
import domain.kernel.entity.IdSource
import util.database.{SharedMemory, SharedTransactor}
import util.jobs.{PostgresRunJobRepository, RunJobs}

import java.time.Clock

final class RunStorage(val runs: RunService, val journal: StepJournal, val leases: LeaseService)

object RunStorage:
  def postgres(
      transactor: Transactor & SharedTransactor,
      clock: Clock,
      ids: IdSource,
      documents: RunService.Documents
  ): RunStorage =
    val leases = LeaseService(transactor, transactor, PostgresLeaseRepository(), clock)
    val jobs = RunJobs(transactor, PostgresRunJobRepository())
    val runs = RunService(jobs, leases, clock, ids, documents)
    RunStorage(
      runs,
      StepJournal(transactor, PostgresStepRepository(), runs, StoredStepFailures(), leases = leases),
      leases
    )

  def inMemory(memory: SharedMemory, clock: Clock, ids: IdSource, documents: RunService.Documents): RunStorage =
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val jobs = RunJobs.InMemory(memory.cell(Map.empty))
    val runs = RunService.InMemory(jobs, leases, clock, ids, documents)
    RunStorage(
      runs,
      StepJournal.InMemory(memory.cell(Vector.empty), runs, StoredStepFailures(), leases = leases),
      leases
    )
