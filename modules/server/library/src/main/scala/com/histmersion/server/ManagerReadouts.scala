package com.histmersion
package server

import api.automation.managers.ManagerInfo
import domain.automation.agents.StepJournal
import domain.automation.managers.{Manager, ManagerControllers}
import domain.kernel.problem.Problems
import domain.library.managers.WatchBacklog
import util.jobs.RunJobs

import java.time.Clock

final class ManagerReadouts(journal: Option[StepJournal], backlog: Option[WatchBacklog], clock: Clock)
    extends ManagerControllers.Readouts:
  def today(managers: Vector[Manager.Id]): Either[Problems, Map[Manager.Id, ManagerControllers.Readouts.Today]] =
    journal.fold[Either[Problems, Map[Manager.Id, ManagerControllers.Readouts.Today]]](Right(Map.empty))(steps =>
      steps
        .managed(managers.map(RunJobs.Manager.lift.rewrapped(_)).toSet, RunJobs.Stamp.dayStart(clock))
        .map(
          _.map((manager, spent) =>
            Manager.Id.lift.rewrapped(manager) -> ManagerControllers.Readouts.Today(
              spent = ManagerInfo.Spent.lift.rewrapped(spent.usd),
              tokens = ManagerInfo.Tokens.lift.rewrapped(spent.tokens)
            )
          )
        )
    )

  def backlogs(managers: Vector[Manager]): Either[Problems, Map[Manager.Id, ManagerInfo.Backlog]] =
    backlog.fold[Either[Problems, Map[Manager.Id, ManagerInfo.Backlog]]](Right(Map.empty))(watching =>
      watching
        .outlooks(managers, Manager.Time.at(clock))
        .map(
          _.map((manager, outlook) =>
            manager -> ManagerInfo.Backlog(
              waiting = ManagerInfo.Count.lift.rewrapped(outlook.waiting),
              days = outlook.days.map(ManagerInfo.Count.lift.rewrapped(_))
            )
          )
        )
    )
