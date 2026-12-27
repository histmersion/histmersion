package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.managers.{Cron, Manager, ManagerService, ManagerState}
import domain.automation.subjects.{Approval, Goal, Subject}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.database.SharedMemory

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class AutopilotProgressSuite extends FunSuite:
  private given Creator = Creator.unrecorded
  private val now = Instant.parse("2026-12-25T10:00:00Z")
  private val clock = Clock.fixed(now, ZoneOffset.UTC)
  private val earlier = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC)
  private val walls = Goal.Slug("zq-walls")
  private val idle = Goal.Slug("zq-idle")

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def facts(slug: Goal.Slug, articles: Vector[Subject]): AutopilotProgress.Facts =
    AutopilotProgress.Facts(slug, Goal.Title("Walls"), Goal.Status.Seeding, None, AutopilotPolicy.Count(4), articles)

  final private class World:
    private val memory = SharedMemory()
    private val cell = memory.cell(ManagerState.empty)
    private val goals: ManagerService.Goals = slug => Right(Set(walls, idle).contains(slug))
    val managers: ManagerService = ManagerService.InMemory(cell, goals, clock)
    val before: ManagerService = ManagerService.InMemory(cell, goals, earlier)

    def manager(id: Manager.Id, goal: Goal.Slug): Manager =
      ok(
        managers.create(
          ManagerService.Created(
            id,
            ManagerKindDefinition.Kind("seed"),
            Some(goal),
            Manager.State.Active,
            Manager.PauseRuns(literal = false),
            Manager.Config.empty,
            Option.empty[Cron.Text],
            Option.empty[Cron.Time]
          )
        )
      )

    def item(
        manager: Manager,
        target: Manager.Item.Target,
        status: Manager.Item.Status,
        by: ManagerService
    ): Manager.Item =
      val added = ok(
        managers.add(
          Manager.Item.Added(
            Manager.Item.Key(manager.id, ManagerKindDefinition.Item("propose-articles"), target),
            Manager.Item.Priority.none,
            None,
            Manager.Item.State.empty,
            Manager.Item.Origin.Selection
          )
        )
      )
      if status == Manager.Item.Status.Pending then added
      else
        val active = ok(
          by.transition(
            added.id,
            Manager.Item.Status.Pending,
            Manager.Item.Change.of(added).modify(_.status).setTo(Manager.Item.Status.Active),
            Manager.Item.Status.Move.Proceed
          )
        )
        if status == Manager.Item.Status.Active then active
        else
          ok(
            by.transition(
              active.id,
              Manager.Item.Status.Active,
              Manager.Item.Change.of(active).modify(_.status).setTo(status),
              Manager.Item.Status.Move.Proceed
            )
          )

  test("a goal's pace counts its managers' work done in the last seven days, its open work and an ETA from both"):
    val world = World()
    val seed = world.manager(Manager.Id("seed:zq-walls"), walls)
    val watch = world.manager(Manager.Id("watch:zq-walls"), walls)
    val _ = world.item(seed, Manager.Item.Target("a"), Manager.Item.Status.Done, world.managers)
    val _ = world.item(seed, Manager.Item.Target("b"), Manager.Item.Status.Done, world.before)
    val _ = world.item(watch, Manager.Item.Target("c"), Manager.Item.Status.Done, world.managers)
    val _ = world.item(watch, Manager.Item.Target("d"), Manager.Item.Status.Pending, world.managers)
    val _ = world.item(watch, Manager.Item.Target("e"), Manager.Item.Status.Active, world.managers)
    val _ = world.item(watch, Manager.Item.Target("f"), Manager.Item.Status.Stopped, world.managers)
    val paced = ok(world.managers.pace(AutopilotProgress.since(Manager.Time.at(clock))))
    val open = ApprovalService.Record(
      Approval.Id(1L),
      ApprovalService
        .Proposed(Approval.Kind("article-plan"), Subject("zq-walls"), None, None, ApprovalService.Payload("{}")),
      DecisionState.Open,
      Creator.unrecorded,
      ApprovalService.At.now(clock),
      None,
      None,
      None
    )
    val onArticle = open.modify(_.id).setTo(Approval.Id(2L)).modify(_.proposed.subject).setTo(Subject("zq-tin"))
    val decided = open.modify(_.id).setTo(Approval.Id(3L)).modify(_.state).setTo(DecisionState.Approved)
    val rows = AutopilotProgress.rows(
      Vector(facts(walls, Vector(Subject("zq-tin"), Subject("zq-tin"))), facts(idle, Vector.empty)),
      ok(world.managers.listed),
      paced,
      Vector(open, onArticle, decided)
    )
    assertEquals(rows.map(_.slug), Vector(idle, walls))
    val found = rows.last
    assertEquals(found.managers.map(_.id), Vector(Manager.Id("seed:zq-walls"), Manager.Id("watch:zq-walls")))
    assertEquals(
      (found.doneLastWeek, found.open, found.articles, found.openApprovals, found.sources),
      (
        AutopilotPolicy.Count(2),
        AutopilotPolicy.Count(2),
        AutopilotPolicy.Count(1),
        AutopilotPolicy.Count(2),
        AutopilotPolicy.Count(4)
      )
    )
    assertEquals(
      found.eta,
      AutopilotPolicy.etaDays(open = AutopilotPolicy.Count(2), doneLastWeek = AutopilotPolicy.Count(2))
    )
    assert(found.eta.nonEmpty)
    assertEquals(found.lastActivity, Some(Manager.Time.at(clock)))

  test("a goal with no managers, or none that finished anything this week, has no ETA"):
    val world = World()
    val seed = world.manager(Manager.Id("seed:zq-walls"), walls)
    val _ = world.item(seed, Manager.Item.Target("a"), Manager.Item.Status.Pending, world.managers)
    val _ = world.item(seed, Manager.Item.Target("b"), Manager.Item.Status.Done, world.before)
    val rows = AutopilotProgress.rows(
      Vector(facts(walls, Vector.empty), facts(idle, Vector.empty)),
      ok(world.managers.listed),
      ok(world.managers.pace(AutopilotProgress.since(Manager.Time.at(clock)))),
      Vector.empty
    )
    assertEquals(
      rows.map(row => (row.slug, row.open, row.doneLastWeek, row.eta)),
      Vector(
        (idle, AutopilotPolicy.Count(0), AutopilotPolicy.Count(0), None),
        (walls, AutopilotPolicy.Count(1), AutopilotPolicy.Count(0), None)
      )
    )
    assertEquals(rows.last.lastActivity, Some(Manager.Time.at(earlier)))
