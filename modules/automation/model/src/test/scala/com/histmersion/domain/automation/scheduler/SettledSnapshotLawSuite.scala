package com.histmersion
package domain.automation.scheduler

import domain.automation.focus.FocusService
import domain.automation.managers.{Manager, SettledItems}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress, ScriptedKind, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}

final class SettledSnapshotLawSuite extends FunSuite:
  import SettledSnapshotLawSuite.*

  test("a snapshot read with only unsettled items and the settled summary equals the one read with every item"):
    val property = Prop.forAll(world, windows) { (items, sized) =>
      val (slots, window) = sized
      val limits = Snapshot.Limits(Pass.Places(2), ObjectiveProgress.Count(1), slots)
      val unsettled = items.filterNot(item => settledStatuses.contains(item.status))
      val summary = SettledItems.summarized(managers, items, runful, window)
      Snapshot.of(read(items, SettledItems.none), limits, now) ==
        Snapshot.of(read(unsettled, summary), limits, now) &&
        summary.recent.size <= SettledItems.Window.counted(window)
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  test("the settled summary's recent items are in one total order, newest millisecond first, then the higher id"):
    val property = Prop.forAll(world) { items =>
      val recent = SettledItems.summarized(managers, items, runful, SettledItems.Window(1000)).recent
      recent.sliding(2).forall {
        case Vector(newer, older) => SettledItems.recentFirst.compare(newer, older) < 0
        case _                    => true
      } && recent.forall(item => item.run.isDefined && runful.contains(item.kind))
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

object SettledSnapshotLawSuite:
  def now: Manager.Time = Manager.Time.at(Clock.fixed(Instant.parse("2026-12-27T12:00:00Z"), ZoneOffset.UTC))
  private def base: Instant = Instant.parse("2026-12-27T11:00:00Z")
  private def first: ManagerKindDefinition.Item = ManagerKindDefinition.Item("first")
  private def second: ManagerKindDefinition.Item = ManagerKindDefinition.Item("second")
  private def idle: ManagerKindDefinition.Item = ManagerKindDefinition.Item("idle")
  private def walls: Goal.Slug = Goal.Slug("zq-walls")
  private def roads: Goal.Slug = Goal.Slug("zq-roads")

  private def pipeline(
      item: ManagerKindDefinition.Item,
      workflow: WorkflowDefinition.Id,
      job: ManagerKindDefinition.JobType.Wire,
      label: ManagerKindDefinition.JobType.Label
  ): ManagerKindDefinition.ItemKind =
    ManagerKindDefinition.ItemKind(
      item,
      ManagerKindDefinition.Work.Pipeline(workflow),
      ManagerKindDefinition.JobType(
        job,
        label,
        ManagerKindDefinition.JobType.Priority(1),
        ManagerKindDefinition.JobType.Weight(1)
      ),
      ManagerKindDefinition.ItemKind.Model.NoModel,
      Vector.empty,
      Vector.empty
    )

  def kind: ScriptedKind = ScriptedKind(
    ManagerKindDefinition.Kind("scripted"),
    Vector(
      pipeline(
        first,
        WorkflowDefinition.Id("first"),
        ManagerKindDefinition.JobType.Wire("first"),
        ManagerKindDefinition.JobType.Label("first")
      ),
      pipeline(
        second,
        WorkflowDefinition.Id("second"),
        ManagerKindDefinition.JobType.Wire("second"),
        ManagerKindDefinition.JobType.Label("second")
      ),
      ScriptedKind.runless(idle, ManagerKindDefinition.JobType.Wire("first"))
    ),
    Vector.empty
  )

  def runful: Set[ManagerKindDefinition.Item] = Set(first, second)

  def settledStatuses: Set[Manager.Item.Status] = Set(
    Manager.Item.Status.Done,
    Manager.Item.Status.Stopped,
    Manager.Item.Status.Failed,
    Manager.Item.Status.Cancelled
  )

  private def manager(id: Manager.Id, goal: Option[Goal.Slug], state: Manager.State): Manager = Manager(
    id,
    kind.kind,
    goal,
    state,
    Manager.PauseRuns(literal = false),
    Manager.Config.empty,
    status = None,
    cron = None,
    nextTick = None,
    created = now,
    updated = now,
    creator = Creator.unrecorded
  )

  def managers: Vector[Manager] = Vector(
    manager(Manager.Id("walls-a"), Some(walls), Manager.State.Active),
    manager(Manager.Id("walls-b"), Some(walls), Manager.State.Paused),
    manager(Manager.Id("roads"), Some(roads), Manager.State.Active),
    manager(Manager.Id("library"), None, Manager.State.Active)
  )

  def read(items: Vector[Manager.Item], settled: SettledItems): Snapshot.Read = Snapshot.Read(
    managers = managers,
    items = items,
    runs = Vector.empty,
    kinds = Vector(kind),
    focus = FocusService.State.empty,
    goals = Vector(
      Snapshot.GoalRecord(walls, now),
      Snapshot.GoalRecord(roads, now),
      Snapshot.GoalRecord(Goal.Slug("zq-empty"), now)
    ),
    facts = Map.empty[Goal.Slug, ObjectiveProgress.Facts],
    drain = Pass.Drain.Working,
    settled = settled
  )

  def windows: Gen[(Ranking.Slots, SettledItems.Window)] = Gen.oneOf(
    (Ranking.Slots(0), SettledItems.Window(0)),
    (Ranking.Slots(1), SettledItems.Window(1)),
    (Ranking.Slots(3), SettledItems.Window(3)),
    (Ranking.Slots(100), SettledItems.Window(100))
  )

  final private case class Spec(
      manager: Manager.Id,
      kind: ManagerKindDefinition.Item,
      status: Manager.Item.Status,
      run: Boolean,
      waiting: Boolean,
      micros: Long
  )

  private def spec: Gen[Spec] =
    for
      owner <- Gen.oneOf(managers.map(_.id))
      of <- Gen.oneOf(first, second, idle)
      status <- Gen.oneOf(Manager.Item.Status.values.toVector)
      run <- Gen.oneOf(true, false)
      waiting <- Gen.frequency(1 -> true, 3 -> false)
      micros <- Gen.choose(0L, 9_000L)
    yield Spec(owner, of, status, run = run, waiting = waiting, micros)

  def world: Gen[Vector[Manager.Item]] =
    Gen.listOf(spec).map(_.toVector.zipWithIndex.map((found, index) => Built.item(found, index.toLong + 1L)))

  private object Built extends Newtype[Long, Pure]:
    def item(spec: Spec, index: Long): Manager.Item =
      val updated = base.plusNanos(spec.micros * 1_000L)
      Manager.Item(
        Manager.Item.Id.lift.carried(carry(index)),
        spec.manager,
        spec.kind,
        Manager.Item.Target("target"),
        spec.status,
        Manager.Item.Priority.none,
        Manager.Item.Attempts(0),
        Manager.Item.Failures(0),
        run = Option.when(spec.run)(Id.v7[RunJobs.Row](base, Id.Random(high = 7L, low = index))),
        evaluated = None,
        notBefore = None,
        hold = Option.when(spec.waiting)(
          Manager.Item.Hold(
            until = None,
            untilSource = None,
            reason = Manager.Item.Hold.Reason("waiting"),
            hint = None,
            untilApproval = Some(Approval.Id(7L)),
            focus = None
          )
        ),
        state = Manager.Item.State.empty,
        outcome = None,
        origin = Manager.Item.Origin.Selection,
        created = now,
        updated = Times.at(updated)
      )

  private object Times extends Newtype[Instant, Pure]:
    def at(instant: Instant): Manager.Time = Manager.Time.lift.carried(carry(instant))
