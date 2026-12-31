package com.histmersion
package server

import domain.automation.agents.{RunService, RunState}
import domain.automation.focus.FocusService
import domain.automation.goals.GoalService
import domain.automation.managers.{Manager, ManagerService, SettledItems}
import domain.automation.scheduler.{ModelStanding, Pass, Ranking, SchedulerService, Snapshot}
import domain.automation.subjects.{Autopilot, Goal, SubjectService}
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
import domain.kernel.problem.Problems
import util.jobs.RunJobs
import util.runtime.Live

import java.time.Clock

final class SchedulerSnapshots(
    managers: ManagerService,
    runs: Option[RunService],
    focus: Option[FocusService],
    goals: GoalService,
    subjects: SubjectService,
    objectives: Vector[ObjectiveProgress],
    kinds: Vector[ManagerKindDefinition],
    clock: Clock,
    standing: Option[SchedulerStanding] = None,
    models: Live[ModelStanding] = Live.fixed(ModelStanding.none)
) extends SchedulerService.Snapshots:
  def read(window: Ranking.Slots): Either[Problems, Snapshot.Read] =
    for
      listed <- managers.listed
      items <- managers.unsettled
      settled <- managers.settled(
        kinds.flatMap(_.items).filter(_.work != ManagerKindDefinition.Work.Runless).map(_.name).toSet,
        SettledItems.Window.lift.rewrapped(window)
      )
      records <- runs.fold[Either[Problems, Vector[RunService.Record]]](Right(Vector.empty))(
        _.recent(SchedulerSnapshots.occupying, RunJobs.Stamp.dayStart(clock))
      )
      state <- focus.fold[Either[Problems, FocusService.State]](Right(FocusService.State.empty))(_.state)
      stored <- goals.snapshot
      facts <- ObjectiveProgress.gathered(objectives, listed.flatMap(_.goal).toSet)
      automation <- subjects.allowance(Autopilot.Time.lift.rewrapped(Manager.Time.at(clock)))
      stood <- standing.fold[Either[Problems, Snapshot.Standing]](Right(Snapshot.Standing.open))(
        _.of(listed, records)
      )
    yield Snapshot.Read(
      managers = listed,
      items = items,
      runs = records,
      kinds = kinds,
      focus = state,
      goals = stored.goals
        .filter(_.goal.status != Goal.Status.Done)
        .map(found => Snapshot.GoalRecord(found.goal.slug, Manager.Time.lift.rewrapped(found.createdAt))),
      facts = facts,
      drain =
        if automation.switch.draining == Autopilot.Draining(literal = true) then Pass.Drain.Draining
        else Pass.Drain.Working,
      standing = ModelStanding.applied(stood, listed, items, kinds, models.current),
      settled = settled
    )

  def item(id: Manager.Item.Id): Either[Problems, Manager.Item] = managers.item(id)

  def manager(id: Manager.Id): Either[Problems, Manager] = managers.found(id)

  def run(item: Manager.Item): Either[Problems, Option[RunService.Record]] =
    (item.run, runs) match
      case (Some(id), Some(service)) => service.found(id).map(Some(_))
      case _                         => Right(None)

object SchedulerSnapshots:
  def occupying: Set[RunState] = Set(RunState.Queued, RunState.Running)
