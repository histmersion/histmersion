package com.histmersion
package server

import domain.automation.focus.FocusService
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.subjects.Goal
import domain.automation.worklists.QueueService
import domain.kernel.creator.Creator
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}

import java.util.Random

final class InMemoryFocusSuite extends FocusServiceContract:
  protected def withFocus[A](goals: Vector[Goal.Slug])(use: FocusService => A): A =
    val memory = SharedMemory()
    val goalState = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(43)), TestComposition.origin)
    val records = GoalRecordService.InMemory(goalState, identity, site)
    goals.foreach { goal =>
      val _ = records
        .put(
          goal,
          GoalRecordService.Put(
            Goal.Title("Focus"),
            Goal.Status.Seeding,
            None,
            Vector.empty,
            Vector.empty,
            start = None,
            end = None,
            None
          )
        )(using Creator.unrecorded)
        .getOrElse(fail("the goal rows"))
    }
    use(
      FocusService.InMemory(
        memory.cell(FocusService.State.empty),
        GoalService.InMemory(goalState, identity, site),
        QueueService.InMemory(memory.cell(Vector.empty), site),
        TestComposition.clock
      )
    )
