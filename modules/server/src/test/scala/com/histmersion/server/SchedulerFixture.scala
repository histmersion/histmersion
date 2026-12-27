package com.histmersion
package server

import domain.automation.agents.RunService
import domain.automation.focus.FocusService
import domain.automation.managers.{Manager, ManagerService, SettledItems}
import domain.automation.scheduler.{Pass, Ranking, SchedulerService, Snapshot}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
import domain.kernel.problem.Problems
import util.database.SharedState

object SchedulerFixture:
  def settings(maxRuns: Pass.Places, managerRuns: Pass.Places): SchedulerService.Settings =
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
      maxRuns = maxRuns,
      overcommit = Pass.Percent(200),
      limits = Snapshot.Limits(
        managerRuns = managerRuns,
        minSources = ObjectiveProgress.Count(1),
        shareWindow = Ranking.Slots(100)
      )
    )

  def job: ManagerKindDefinition.JobType = ManagerKindDefinition.JobType(
    ManagerKindDefinition.JobType.Wire("scripted"),
    ManagerKindDefinition.JobType.Label("scripted"),
    ManagerKindDefinition.JobType.Priority(1),
    ManagerKindDefinition.JobType.Weight(1)
  )

  def service(
      managers: ManagerService,
      runs: RunService,
      kinds: Vector[ManagerKindDefinition],
      settings: SchedulerService.Settings
  ): SchedulerService =
    SchedulerService.InMemory(
      SharedState(Option.empty[SchedulerService.Chosen]),
      Snapshots(managers, runs, kinds, Vector.empty, Pass.Drain.Working),
      settings,
      TestComposition.clock
    )

  final class Snapshots(
      managers: ManagerService,
      runs: RunService,
      kinds: Vector[ManagerKindDefinition],
      goals: Vector[Snapshot.GoalRecord],
      drain: Pass.Drain
  ) extends SchedulerService.Snapshots:
    def read(window: Ranking.Slots): Either[Problems, Snapshot.Read] =
      for
        listed <- managers.listed
        items <- managers.unsettled
        settled <- managers.settled(
          kinds.flatMap(_.items).map(_.name).toSet,
          SettledItems.Window.lift.rewrapped(window)
        )
        records <- runs.listed
      yield Snapshot.Read(
        managers = listed,
        items = items,
        runs = records,
        kinds = kinds,
        focus = FocusService.State.empty,
        goals = goals,
        facts = Map.empty[Goal.Slug, ObjectiveProgress.Facts],
        drain = drain,
        settled = settled
      )

    def item(id: Manager.Item.Id): Either[Problems, Manager.Item] = managers.item(id)
    def manager(id: Manager.Id): Either[Problems, Manager] = managers.found(id)
    def run(item: Manager.Item): Either[Problems, Option[RunService.Record]] =
      item.run.fold[Either[Problems, Option[RunService.Record]]](Right(None))(id => runs.found(id).map(Some(_)))
