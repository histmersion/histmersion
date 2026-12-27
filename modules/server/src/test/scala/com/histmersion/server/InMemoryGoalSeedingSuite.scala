package com.histmersion
package server

import domain.automation.focus.FocusService
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{ManagerService, ManagerState}
import domain.automation.subjects.{Goal, SubjectService, SubjectState}
import domain.automation.worklists.QueueService
import domain.library.LibraryState
import domain.library.acquisition.{AttemptService, CandidateService, WorklistService}
import domain.library.sources.{Samples, SourceService}
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}

import hearth.kindlings.optics.syntax.*

import java.util.Random

final class InMemoryGoalSeedingSuite extends GoalSeedingContract:
  protected def withWorld[A](use: GoalSeedingContract.World => A): A =
    val memory = SharedMemory()
    val clock = LeaseServiceContract.moving
    val site = Carried.Site(clock, Ids(clock, Random(71)), TestComposition.origin)
    val goalState = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    val goals = GoalService.InMemory(goalState, identity, site)
    val queues = QueueService.InMemory(memory.cell(Vector.empty), site)
    val worklist = WorklistService.InMemory(memory.cell(WorklistService.State.empty), clock)
    val subjectState = memory.cell(SubjectState.empty)
    use(
      GoalSeedingContract.World(
        goals = goals,
        records = GoalRecordService.InMemory(goalState, identity, site),
        focus = FocusService.InMemory(memory.cell(FocusService.State.empty), goals, queues, clock),
        managers = ManagerService.InMemory(memory.cell(ManagerState.empty), ManagerService.Goals.over(goals), clock),
        candidates = CandidateService.InMemory(memory.cell(CandidateService.State.empty), clock),
        sources = SourceService.InMemory(memory.cell(LibraryState.empty), Samples.site.modify(_.clock).setTo(clock)),
        subjects = SubjectService.InMemory(subjectState),
        worklist = worklist,
        attempts = AttemptService.InMemory(memory.cell(Map.empty), worklist),
        queues = queues,
        known = new GoalSeedingContract.Known:
          def goal(goal: Goal, links: Vector[Goal.Link]): Unit =
            val _ = subjectState.updateAndGet(state =>
              state.modify(_.goals).using(_ :+ goal).modify(_.links).using(_ ++ links)
            )
        ,
        clock = clock
      )
    )
