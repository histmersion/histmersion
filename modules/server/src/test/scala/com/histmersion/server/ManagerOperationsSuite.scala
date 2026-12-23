package com.histmersion
package server

import api.automation.goals.{Goal as WireGoal, GoalOperations}
import api.automation.managers.{ManagerInfo, ManagerOperations}
import domain.automation.subjects.Goal
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import domain.library.workflows.SourceObjectives
import util.settings.Access

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ManagerOperationsSuite extends FunSuite:
  private def composition: Composition^ =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition

  private def outcomes[A](found: Either[Problems, A]): Vector[Outcome] =
    found.fold(_.toVector.map(_.outcome), value => fail(s"expected a refusal, got ${value.toString}"))

  test("the managers' operations answer through the registry: an empty list, refused words and unknown kinds"):
    val served = composition
    val handlers = served.managerHandlers
    assertEquals(
      handlers.answer(ManagerOperations.ListManagers, (), Principal.Local),
      Right(ManagerInfo.List(Vector.empty))
    )
    assertEquals(
      outcomes(
        handlers.answer(
          ManagerOperations.ListItems,
          (ManagerInfo.Id("review"), Some(ManagerInfo.Status("sleeping")), None, None),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )
    assertEquals(
      outcomes(
        handlers.answer(
          ManagerOperations.PatchItem,
          (
            ManagerInfo.Id("review"),
            ManagerInfo.ItemId(1L),
            ManagerInfo.Patch(
              ManagerInfo.Action("nap"),
              priority = None,
              until = None,
              untilSource = None,
              reason = None
            )
          ),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )
    assertEquals(
      outcomes(
        handlers.answer(
          ManagerOperations.RemoveSchedule,
          (WireGoal.Slug("rome"), ManagerInfo.Sweep("weather")),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )
    assertEquals(
      outcomes(
        handlers.answer(
          ManagerOperations.CreateManager,
          ManagerInfo.Create(ManagerInfo.Kind("nobody"), None, None, None, None, None, None),
          Principal.Local
        )
      ),
      Vector(Outcome.Usage)
    )
    assertEquals(
      outcomes(handlers.answer(ManagerOperations.ShowManager, ManagerInfo.Id("review"), Principal.Local)),
      Vector(Outcome.NotFound)
    )

  test("a research area is all or none: a seeding manager no kind provides leaves no goal behind"):
    val served = composition
    val asked = ManagerInfo.Area(
      slug = WireGoal.Slug("zq-area"),
      goal = WireGoal.Put(
        title = WireGoal.Title("An area"),
        status = None,
        notes = None,
        tags = None,
        regions = None,
        periodStart = None,
        periodEnd = None,
        parentSlug = None,
        createdBy = None,
        via = None
      ),
      plan = None,
      seed = Some(ManagerInfo.Flag(literal = true)),
      watch = None,
      createdBy = None,
      via = None
    )
    assertEquals(
      outcomes(served.managerHandlers.answer(ManagerOperations.CreateArea, asked, Principal.Local)),
      Vector(Outcome.Usage)
    )
    assertEquals(
      outcomes(served.goalHandlers.answer(GoalOperations.GetGoal, WireGoal.Slug("zq-area"), Principal.Local)),
      Vector(Outcome.NotFound)
    )
    val unseeded = asked.modify(_.seed).setTo(None)
    val plain = served.managerHandlers.answer(ManagerOperations.CreateArea, unseeded, Principal.Local)
    assertEquals(
      plain.map(created => (created.goal.slug, created.seed, created.watch)),
      Right((WireGoal.Slug("zq-area"), None, None))
    )
    assertEquals(
      outcomes(served.managerHandlers.answer(ManagerOperations.CreateArea, unseeded, Principal.Local)),
      Vector(Outcome.Conflict)
    )
    val _ = served.goalHandlers.answer(
      GoalOperations.LinkGoal,
      (
        WireGoal.Slug("zq-area"),
        WireGoal.LinkAdd(WireGoal.Link.Kind.Source, WireGoal.Link.Ref("walls2020"), None, None, None)
      ),
      Principal.Local
    )
    val area = Goal.Slug("zq-area")
    val other = Goal.Slug("zq-none")
    assertEquals(
      ObjectiveProgress
        .gathered(Vector(SourceObjectives(served.goals)), Set(area, other))
        .map(found => found.view.mapValues(_.sources).toMap),
      Right(Map(area -> ObjectiveProgress.Count(1), other -> ObjectiveProgress.Count(0)))
    )
