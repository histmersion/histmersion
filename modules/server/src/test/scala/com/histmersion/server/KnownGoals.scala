package com.histmersion
package server

import domain.automation.goals.{GoalRecordService, GoalService, PostgresGoalRepository}
import domain.automation.managers.ManagerService
import domain.automation.subjects.Goal
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}

import munit.Assertions.fail

import java.util.Random

object KnownGoals:
  def of(memory: SharedMemory, slugs: Vector[Goal.Slug]): ManagerService.Goals =
    val state = memory.cell(GoalService.State.empty)
    val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(83)), TestComposition.origin)
    val records = GoalRecordService.InMemory(state, identity, site)
    slugs.foreach(slug =>
      records
        .put(
          slug,
          GoalRecordService
            .Put(
              Goal.Title("Known goal"),
              Goal.Status.Planned,
              None,
              Vector.empty,
              Vector.empty,
              start = None,
              end = None,
              None
            )
        )(using Creator.unrecorded)
        .fold(problems => fail(problems.toString), _ => ())
    )
    ManagerService.Goals.over(GoalService.InMemory(state, identity, site))

  def none(memory: SharedMemory): ManagerService.Goals = of(memory, Vector.empty)

  def stored(transactor: Transactor): ManagerService.Goals =
    ManagerService.Goals.over(GoalService(transactor, PostgresGoalRepository()))
