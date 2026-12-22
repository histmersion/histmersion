package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.worklists.QueueService
import domain.library.LibraryState
import domain.library.acquisition.{AssessmentService, WorklistService}
import domain.library.sources.{Samples, SourceService}
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}

import java.util.Random

final class InMemoryCurrencyWorkflowSuite extends CurrencyWorkflowContract:
  protected def withWorld[A](use: CurrencyWorkflowContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    val sources = SourceService.InMemory(memory.cell(LibraryState.empty), Samples.site)
    val goalState = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    val site = Carried.Site(clock, Ids(clock, Random(61)), TestComposition.origin)
    use(
      CurrencyWorkflowContract.World(
        storage = RunStorage.inMemory(memory, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
        sources = sources,
        assessments = AssessmentService.InMemory(memory.cell(AssessmentService.State.empty), sources, clock),
        goals = GoalService.InMemory(goalState, identity, site),
        records = GoalRecordService.InMemory(goalState, identity, site),
        queues = QueueService.InMemory(memory.cell(Vector.empty), site),
        worklist = WorklistService.InMemory(memory.cell(WorklistService.State.empty), clock),
        approvals = ApprovalService.InMemory(memory, memory.cell(Vector.empty), clock),
        transaction = memory,
        clock = clock
      )
    )
