package com.histmersion
package server

import api.automation.goals.{Goal as WireGoal, GoalOperations}
import api.automation.scheduler.{SchedulerInfo, SchedulerOperations}
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import util.settings.Access

import munit.FunSuite

final class SchedulerOperationsSuite extends FunSuite:
  private def composition: Composition^ =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def outcomes[A](found: Either[Problems, A]): Vector[Outcome] =
    found.fold(_.toVector.map(_.outcome), value => fail(s"expected a refusal, got ${value.toString}"))

  test("the scheduler answers a dry pass from config; a strategy is kept with who chose it and default goes back"):
    val handlers = composition.schedulerHandlers
    val dry = ok(handlers.answer(SchedulerOperations.ShowScheduler, None, Principal.Local))
    assertEquals(
      (dry.strategy, dry.from, dry.mode, dry.waitingTotal),
      (
        SchedulerInfo.Strategy("type-balanced"),
        SchedulerInfo.Text("config"),
        SchedulerInfo.Text("dry"),
        SchedulerInfo.Count(0)
      )
    )
    val chosen = ok(
      handlers.answer(
        SchedulerOperations.SetStrategy,
        SchedulerInfo.Choice(SchedulerInfo.Strategy("Goal-First"), Some(SchedulerInfo.Text("owner"))),
        Principal.Local
      )
    )
    assertEquals(
      (chosen.strategy, chosen.from, chosen.changedBy, chosen.changes),
      (
        SchedulerInfo.Strategy("goal-first"),
        SchedulerInfo.Text("person"),
        Some(SchedulerInfo.Text("owner")),
        Vector(SchedulerInfo.Text("strategy goal-first (by owner)"))
      )
    )
    val back = ok(
      handlers.answer(
        SchedulerOperations.SetStrategy,
        SchedulerInfo.Choice(SchedulerInfo.Strategy("default"), None),
        Principal.Local
      )
    )
    assertEquals((back.strategy, back.from), (SchedulerInfo.Strategy("type-balanced"), SchedulerInfo.Text("config")))
    assertEquals(
      outcomes(
        handlers.answer(
          SchedulerOperations.SetStrategy,
          SchedulerInfo.Choice(SchedulerInfo.Strategy("fastest"), None),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )

  test("why refuses an unknown item and an unknown open target; stalls answer for no goal"):
    val handlers = composition.schedulerHandlers
    assertEquals(
      outcomes(handlers.answer(SchedulerOperations.WhyItem, SchedulerInfo.Ref("#41"), Principal.Local)),
      Vector(Outcome.NotFound)
    )
    assertEquals(
      outcomes(handlers.answer(SchedulerOperations.WhyItem, SchedulerInfo.Ref("rome-walls"), Principal.Local)),
      Vector(Outcome.NotFound)
    )
    val stalls = ok(handlers.answer(SchedulerOperations.ShowStalls, Some(SchedulerInfo.Days(5)), Principal.Local))
    assertEquals((stalls.days, stalls.stalls), (SchedulerInfo.Days(5), Vector.empty))

  test("the focus: max from config until a person sets it, pins and priorities kept, an unknown action refused"):
    val served = composition
    val handlers = served.schedulerHandlers
    val rome = WireGoal.Put(
      title = WireGoal.Title("Rome"),
      status = None,
      notes = None,
      tags = None,
      regions = None,
      periodStart = None,
      periodEnd = None,
      parentSlug = None,
      createdBy = None,
      via = None
    )
    val _ = ok(served.goalHandlers.answer(GoalOperations.PutGoal, (WireGoal.Slug("rome"), rome), Principal.Local))
    val shown = ok(handlers.answer(SchedulerOperations.ShowFocus, (), Principal.Local))
    assertEquals((shown.from, shown.inForce), (SchedulerInfo.Text("config"), SchedulerInfo.Flag(literal = false)))
    val capped = ok(
      handlers.answer(
        SchedulerOperations.SetFocus,
        SchedulerInfo.FocusSet(SchedulerInfo.Action("max"), None, Some(SchedulerInfo.Level(3))),
        Principal.Local
      )
    )
    assertEquals((capped.max, capped.from), (Some(SchedulerInfo.Count(3)), SchedulerInfo.Text("person")))
    val _ = ok(
      handlers.answer(
        SchedulerOperations.SetFocus,
        SchedulerInfo.FocusSet(SchedulerInfo.Action("pin"), Some(WireGoal.Slug("rome")), None),
        Principal.Local
      )
    )
    assertEquals(
      outcomes(
        handlers.answer(
          SchedulerOperations.SetFocus,
          SchedulerInfo.FocusSet(SchedulerInfo.Action("pin"), Some(WireGoal.Slug("carthage")), None),
          Principal.Local
        )
      ),
      Vector(Outcome.NotFound)
    )
    val reset = ok(
      handlers.answer(
        SchedulerOperations.SetFocus,
        SchedulerInfo.FocusSet(SchedulerInfo.Action("max"), None, None),
        Principal.Local
      )
    )
    assertEquals(reset.from, SchedulerInfo.Text("config"))
    assertEquals(
      outcomes(
        handlers.answer(
          SchedulerOperations.SetFocus,
          SchedulerInfo.FocusSet(SchedulerInfo.Action("pin"), None, None),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )
    assertEquals(
      outcomes(
        handlers.answer(
          SchedulerOperations.SetFocus,
          SchedulerInfo.FocusSet(SchedulerInfo.Action("shuffle"), None, None),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )
