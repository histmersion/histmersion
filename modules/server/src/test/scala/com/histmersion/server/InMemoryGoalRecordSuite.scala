package com.histmersion
package server

import domain.automation.goals.{GoalRecordService, GoalService}
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}

import java.util.Random

final class InMemoryGoalRecordSuite extends GoalRecordContract:
  import GoalRecordContract.*

  protected def withWorld[A](use: World => A): A =
    val memory = SharedMemory()
    val state = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(61)), TestComposition.origin)
    use(
      World(
        goals = GoalService.InMemory(state, identity, site),
        records = GoalRecordService.InMemory(state, identity, site)
      )
    )
