package com.histmersion
package domain.automation.scheduler

import domain.automation.focus.FocusService
import domain.automation.managers.{Cron, Manager}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress, ScriptedKind, WorkflowDefinition}
import domain.kernel.creator.Creator
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ScheduleLawSuite extends FunSuite:
  private val instant = Instant.parse("2026-12-23T12:00:00Z")
  private val now = Manager.Time.at(Clock.fixed(instant, ZoneOffset.UTC))
  private val work = ManagerKindDefinition.Item("work")
  private val kind = ScriptedKind(
    ManagerKindDefinition.Kind("scripted"),
    Vector(
      ManagerKindDefinition.ItemKind(
        work,
        ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("scripted")),
        ManagerKindDefinition.JobType(
          ManagerKindDefinition.JobType.Wire("work"),
          ManagerKindDefinition.JobType.Label("work"),
          ManagerKindDefinition.JobType.Priority(1),
          ManagerKindDefinition.JobType.Weight(1)
        ),
        ManagerKindDefinition.ItemKind.Model.NoModel,
        Vector.empty,
        Vector.empty
      )
    ),
    Vector.empty
  )

  private def at(text: String): Manager.Time = Manager.Time.at(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def manager(id: String, goal: Option[Goal.Slug], cron: Option[Cron.Text]): Manager = Manager(
    Manager.Id.lift.carried(Named.of(id)),
    kind.kind,
    goal,
    Manager.State.Active,
    Manager.PauseRuns(literal = false),
    Manager.Config.empty,
    status = None,
    cron = cron,
    nextTick = None,
    created = now,
    updated = now,
    creator = Creator.unrecorded
  )

  private def item(id: Long, of: Manager, target: String): Manager.Item = Manager.Item(
    Manager.Item.Id.lift.carried(Numbered.of(id)),
    of.id,
    work,
    Manager.Item.Target.lift.carried(Named.of(target)),
    Manager.Item.Status.Pending,
    Manager.Item.Priority.none,
    Manager.Item.Attempts(0),
    Manager.Item.Failures(0),
    run = None,
    evaluated = None,
    notBefore = None,
    hold = None,
    state = Manager.Item.State.empty,
    outcome = None,
    origin = Manager.Item.Origin.Selection,
    created = now,
    updated = now
  )

  private def settings(maxRuns: Int): SchedulerService.Settings =
    SchedulerService.Settings(
      ranking = Ranking.Settings(
        strategy = Ranking.Strategy.TypeBalanced,
        agingHours = Ranking.Hours(24),
        maxWaitHours = Ranking.Hours(72),
        minShare = Ranking.Permille(0),
        gatheringSlots = Ranking.Slots.none,
        priorities = Map.empty,
        weights = Map.empty
      ),
      maxRuns = Pass.Places.lift.carried(Counted.of(maxRuns)),
      overcommit = Pass.Percent(200),
      limits = Snapshot.Limits(Pass.Places(5), ObjectiveProgress.Count(1), Ranking.Slots(10))
    )

  private def decided(
      managers: Vector[Manager],
      items: Vector[Manager.Item],
      maxRuns: Int
  ): SchedulerService.Decision =
    val chosen = settings(maxRuns)
    val snapshot = Snapshot.of(
      Snapshot.Read(
        managers = managers,
        items = items,
        runs = Vector.empty,
        kinds = Vector(kind),
        focus = FocusService.State.empty,
        goals = Vector.empty,
        facts = Map.empty,
        drain = Pass.Drain.Working
      ),
      chosen.limits,
      now
    )
    SchedulerService.decided(snapshot, chosen, None, SchedulerService.Mode.Live)

  test("law: a cron with no tick stored fires at Cron.next; a stored tick ahead is kept, one behind is due"):
    val daily = manager("watch", Some(Goal.Slug("rome")), Some(Cron.Text("0 6 * * *")))
    val expected = Cron
      .parse(Cron.Text("0 6 * * *"))
      .toOption
      .flatMap(_.next(Manager.Time.firing(now)))
      .map(Manager.Time.of)
    assertEquals(expected, Some(at("2026-12-24T06:00:00Z")))
    assertEquals(Schedule.firing(daily, now).map(_.next), expected.map(Schedule.Next.At(_)))
    val ahead = daily.modify(_.nextTick).setTo(Some(Manager.Time.firing(at("2026-12-23T18:00:00Z"))))
    assertEquals(Schedule.firing(ahead, now).map(_.next), Some(Schedule.Next.At(at("2026-12-23T18:00:00Z"))))
    val behind = daily.modify(_.nextTick).setTo(Some(Manager.Time.firing(at("2026-12-23T06:00:00Z"))))
    assertEquals(Schedule.firing(behind, now).map(_.next), Some(Schedule.Next.Due))
    val paused = daily.modify(_.state).setTo(Manager.State.Paused)
    assertEquals(Schedule.firing(paused, now).map(_.next), Some(Schedule.Next.Off(Manager.State.Paused)))
    assertEquals(Schedule.firing(manager("plain", goal = None, cron = None), now), None)

  test("law: every waiting item carries the pass's own reason and place, and started items are counted per goal"):
    val rome = manager("rome-work", Some(Goal.Slug("rome")), cron = None)
    val troy = manager("troy-work", Some(Goal.Slug("troy")), cron = None)
    val items = Vector(item(1L, rome, "a"), item(2L, troy, "b"), item(3L, rome, "c"))
    val decision = decided(Vector(rome, troy), items, maxRuns = 1)
    val schedule = Schedule.of(Vector(rome, troy), items, decision, now, Some(now))
    val waits = schedule.goals.flatMap(_.waiting).map(found => (found.item, found.why, found.position))
    assertEquals(
      waits.sortBy(found => Numbered.number(found._1)),
      decision.waiting
        .map(found => (found.candidate.item.id, found.why, found.position))
        .sortBy(found => Numbered.number(found._1))
    )
    assertEquals(schedule.goals.flatMap(_.started).toSet, decision.started.map(_.candidate.item.id).toSet)
    assertEquals(schedule.goals.flatMap(_.holds).distinct, Vector(Pass.Why.NoPlaceFree))
    assertEquals(schedule.lastPass, Some(now))
    assertEquals(schedule.mode, SchedulerService.Mode.Live)

  test("rows sort by the next firing, a due one first, then by goal; a goal with nothing scheduled is left out"):
    val due = manager("due", Some(Goal.Slug("zeta")), Some(Cron.Text("@hourly")))
      .modify(_.nextTick)
      .setTo(Some(Manager.Time.firing(at("2026-12-23T11:00:00Z"))))
    val soon = manager("soon", Some(Goal.Slug("beta")), Some(Cron.Text("0 13 * * *")))
    val late = manager("late", Some(Goal.Slug("alpha")), Some(Cron.Text("0 6 * * *")))
    val idle = manager("idle", Some(Goal.Slug("omega")), cron = None)
    val busy = manager("busy", Some(Goal.Slug("gamma")), cron = None)
    val waiting = item(9L, busy, "waiting")
    val schedule = Schedule.of(
      Vector(idle, late, busy, soon, due),
      Vector(waiting),
      decided(Vector(idle, late, busy, soon, due), Vector(waiting), maxRuns = 0),
      now,
      None
    )
    assertEquals(
      schedule.goals.map(_.goal),
      Vector(Goal.Slug("zeta"), Goal.Slug("beta"), Goal.Slug("alpha"), Goal.Slug("gamma")).map(Some(_))
    )
    assertEquals(schedule.goals.head.firings.map(_.next), Vector(Schedule.Next.Due))

  test("the earliest not-yet-due pending item of a goal is its next work"):
    val rome = manager("rome-work", Some(Goal.Slug("rome")), cron = None)
    val later = item(4L, rome, "later").modify(_.notBefore).setTo(Some(at("2026-12-23T15:00:00Z")))
    val sooner = item(5L, rome, "sooner").modify(_.notBefore).setTo(Some(at("2026-12-23T13:00:00Z")))
    val schedule = Schedule.of(Vector(rome), Vector(later, sooner), decided(Vector(rome), Vector.empty, 1), now, None)
    assertEquals(schedule.goals.map(_.notDueUntil), Vector(Some(at("2026-12-23T13:00:00Z"))))

  private object Named extends Newtype[String, Pure]:
    def of(text: String): Named.T = carry(text)

  private object Numbered extends Newtype[Long, Pure]:
    def of(number: Long): Numbered.T = carry(number)
    def number(id: Manager.Item.Id): Long = unwrap(lift.carried(id))

  private object Counted extends Newtype[Int, Pure]:
    def of(count: Int): Counted.T = carry(count)
